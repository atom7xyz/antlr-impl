package xyz.atom7.semantic;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import xyz.atom7.api.parser.semantic.SemanticError;
import xyz.atom7.api.parser.semantic.SemanticWarning;
import xyz.atom7.parser.asm8088.ASM8088ParseResult;
import xyz.atom7.parser.asm8088.ASM8088ParserHelper;
import xyz.atom7.parser.asm8088.semantic.ASM8088SemanticAnalyzer;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static xyz.atom7.Utils.codeWritten;

/**
 * Comprehensive tests for the 8088 semantic analyzer.
 */
public class ASM8088SemanticAnalyzerTest
{
    private ASM8088ParserHelper parserHelper;

    @BeforeEach
    void setUp()
    {
        parserHelper = new ASM8088ParserHelper();
    }

    @Test
    @DisplayName("Valid program should have no semantic errors")
    public void testValidProgram()
    {
        String validCode = codeWritten(
                "_PRINTF = 127",
                "_EXIT = 1",
                "",
                ".SECT .TEXT",
                "main:",
                "    MOV AX, 0x1000",
                "    MOV BX, AX",
                "    JMP count_loop",
                "count_loop:",
                "    INC CX",
                "    CMP CX, 10",
                "    JNE count_loop",
                "    PUSH 0",
                "    PUSH _EXIT",
                "    SYS",
                "",
                ".SECT .DATA",
                "message: .ASCII \"Hello, world!\\0\"",
                "var1: .BYTE 1, 2, 3",
                "buffer: .SPACE 10"
        );

        ASM8088ParseResult result = parserHelper.parseString(validCode);
        assertTrue(result.getParserErrors().isEmpty(),
                "Valid program should have no parser errors: " + result.getParserErrors());
        assertTrue(result.getSemanticErrors().isEmpty(),
                "Valid program should have no semantic errors: " + result.getSemanticErrors());
    }

    @Test
    @DisplayName("Should parse and semantically validate all 8088 example files without errors")
    public void testExampleFiles() throws IOException
    {
        URL resourceUrl = getClass().getClassLoader().getResource("examples/8088");
        assertNotNull(resourceUrl, "Examples directory examples/8088 not found in resources");

        File dir = new File(resourceUrl.getFile());
        File[] files = dir.listFiles((d, name) -> name.endsWith(".asm"));
        assertNotNull(files);
        assertEquals(15, files.length, "Expected 15 bundled 8088 example files");

        for (File file : files)
        {
            ASM8088ParseResult result = parserHelper.parseFile(file.getAbsolutePath());
            assertTrue(result.getParserErrors().isEmpty(),
                    "Example " + file.getName() + " should have no parser errors: " + result.getParserErrors());
            assertTrue(result.getSemanticErrors().isEmpty(),
                    "Example " + file.getName() + " should have no semantic errors: " + result.getSemanticErrors());
        }
    }

    @Nested
    @DisplayName("Operand Count Validation")
    class OperandCountTests
    {
        @Test
        @DisplayName("Should report POP alone (missing operand) as a semantic error")
        void testPopAlone()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    POP"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size(), "Expected exactly 1 error: " + errors);
            assertTrue(errors.get(0).getMessage().contains("POP")
                    && errors.get(0).getMessage().contains("expects 1 operand, found 0"));
            assertEquals(3, errors.get(0).getLine());
        }

        @Test
        @DisplayName("Should report standalone POP without section or trailing newline as a semantic error")
        void testPopAloneMinimal()
        {
            ASM8088ParseResult result = parserHelper.parseString("POP");
            assertTrue(result.getParserErrors().isEmpty(), "Should parse without syntax errors");
            assertEquals(1, result.getSemanticErrors().size());
            assertTrue(result.getSemanticErrors().get(0).getMessage().contains("POP"));
            assertTrue(result.getSemanticErrors().get(0).getMessage().contains("expects 1 operand, found 0"));
        }

        @Test
        @DisplayName("Should reject missing operands on 1-operand and 2-operand instructions")
        void testMissingOperands()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    PUSH",
                    "    INC",
                    "    DEC",
                    "    NOT",
                    "    MUL",
                    "    DIV",
                    "    MULB",
                    "    DIVB",
                    "    JMP",
                    "    CALL",
                    "    LOOP",
                    "    MOV",
                    "    MOV AX",
                    "    ADD AX",
                    "    CMP BX",
                    "    MOVB AL",
                    "    ADDB"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(17, errors.size(), "Every instruction with missing operands should error: " + errors);
        }

        @Test
        @DisplayName("Should reject operands passed to 0-operand instructions")
        void testOperandsOnZeroOpInstructions()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    RET AX",
                    "    HLT 0",
                    "    NOP 1",
                    "    SYS 1"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(4, errors.size(), "All 0-op instructions with operands should error: " + errors);
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("expects 0 operands")));
        }

        @Test
        @DisplayName("Should reject excess operands on 1-operand and 2-operand instructions")
        void testExcessOperands()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    POP AX, BX",
                    "    PUSH AX, BX",
                    "    INC AX, 1",
                    "    JMP main, main",
                    "    MOV AX, BX, CX",
                    "    ADD AX, BX, CX",
                    "    MOVB AL, BL, CL"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(7, errors.size(), "Every instruction with too many operands should error: " + errors);
        }

        @Test
        @DisplayName("Should reject missing or extra operands on conditional jumps, LOOP, and JCXZ")
        void testConditionalJumpOperandCounts()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    JE",
                    "    JG main, main",
                    "    JCXZ",
                    "    LOOP main, main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(4, errors.size(), "Expected 4 operand-count errors: " + errors);
        }

        @Test
        @DisplayName("Should reject missing or extra operands on byte unary instructions")
        void testByteUnaryOperandCounts()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    INCB",
                    "    DECB",
                    "    NOTB",
                    "    INCB AL, BL"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(4, errors.size(), "Expected 4 operand-count errors: " + errors);
        }
    }

    @Nested
    @DisplayName("Operand Kind, Writability, and Memory-to-Memory Rules")
    class OperandKindTests
    {
        @Test
        @DisplayName("Should reject immediate or constant destinations")
        void testImmediateDestinations()
        {
            String code = codeWritten(
                    "C = 5",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV 5, AX",
                    "    MOV C, AX",
                    "    ADD 1, AX",
                    "    SUB C, BX",
                    "    CMP 10, AX",
                    "    INC 5",
                    "    DEC C",
                    "    NOT 0xFF",
                    "    POP 5",
                    "    POP C",
                    "    MOVB 5, AL",
                    "    CMPB 0, AL"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(12, errors.size(), "All immediate/constant destinations should error: " + errors);
        }

        @Test
        @DisplayName("Should reject memory-to-memory operations")
        void testMemoryToMemoryForbidden()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "a: .BYTE 1",
                    "b: .BYTE 2",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV [a], [b]",
                    "    ADD [a], [b]",
                    "    CMP [a], [b]",
                    "    MOVB [a], [b]",
                    "    ADDB [a], [b]"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(5, errors.size(), "Memory-to-memory operations should error: " + errors);
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("memory-to-memory")));
        }

        @Test
        @DisplayName("Should allow valid memory-register and memory-immediate operations")
        void testValidMemoryOperations()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "a: .BYTE 1, 2",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV [a], 5",
                    "    MOVB [a], 5",
                    "    MOV AL, [a]",
                    "    MOV [a], AL",
                    "    ADD [a], 1",
                    "    CMP [a], 0",
                    "    INC [a]",
                    "    PUSH [a]",
                    "    POP [a]"
            );

            assertTrue(analyzeErrors(code).isEmpty());
        }

        @Test
        @DisplayName("Should reject immediate or constant destination on byte unary instructions")
        void testByteUnaryImmediateDestinations()
        {
            String code = codeWritten(
                    "C = 5",
                    ".SECT .TEXT",
                    "main:",
                    "    INCB 5",
                    "    DECB C",
                    "    NOTB 1"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(3, errors.size(), "Expected 3 destination errors: " + errors);
        }

        @Test
        @DisplayName("Should allow immediates, constants, and data expressions in PUSH")
        void testPushValidValueOperands()
        {
            String code = codeWritten(
                    "C = 10",
                    ".SECT .DATA",
                    "arr: .BYTE 1, 2",
                    "end_arr: .BYTE 0",
                    ".SECT .TEXT",
                    "main:",
                    "    PUSH 0",
                    "    PUSH -1",
                    "    PUSH 0xFFFF",
                    "    PUSH C",
                    "    PUSH arr",
                    "    PUSH end_arr-arr"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should reject code labels in PUSH and labels in POP")
        void testPushPopLabelRestrictions()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "arr: .BYTE 1",
                    ".SECT .TEXT",
                    "main:",
                    "    PUSH helper",
                    "    POP helper",
                    "    POP arr",
                    "    CALL helper",
                    "helper:",
                    "    RET"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertTrue(errors.size() >= 3, "Expected errors for PUSH/POP on labels: " + errors);
        }

        @Test
        @DisplayName("Should allow immediate, register, and memory operands for MUL/DIV/MULB/DIVB")
        void testMulDivValidOperands()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "v: .BYTE 3, 0",
                    ".SECT .TEXT",
                    "main:",
                    "    MUL 7",
                    "    DIV 2",
                    "    MUL [v]",
                    "    MUL AL",
                    "    MUL CX",
                    "    MULB 11",
                    "    DIVB [v]"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should reject segment registers and code labels in MUL/DIV/MULB/DIVB")
        void testMulDivInvalidOperands()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MUL CS",
                    "    DIV ES",
                    "    MUL helper",
                    "    DIVB helper",
                    "    CALL helper",
                    "helper:",
                    "    RET"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(4, errors.size(), "Expected 4 MUL/DIV operand errors: " + errors);
        }

        @Test
        @DisplayName("Should allow memory as first operand of CMP and CMPB")
        void testCmpMemoryFirstOperand()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "v: .BYTE 1, 2",
                    ".SECT .TEXT",
                    "main:",
                    "    CMP [v], 5",
                    "    CMP [v], AX",
                    "    CMPB [v], 5",
                    "    CMPB [v], AL"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should reject memory-to-memory across all byte two-operand instructions")
        void testByteTwoOpMemoryToMemoryAll()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "a: .BYTE 1",
                    "b: .BYTE 2",
                    ".SECT .TEXT",
                    "main:",
                    "    ADCB [a], [b]",
                    "    SBBB [a], [b]",
                    "    ANDB [a], [b]",
                    "    ORB [a], [b]",
                    "    XORB [a], [b]",
                    "    CMPB [a], [b]"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(6, errors.size(), "Expected 6 memory-to-memory errors: " + errors);
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("memory-to-memory")));
        }
    }

    @Nested
    @DisplayName("Register Width and Segment Register Rules")
    class RegisterRulesTests
    {
        @Test
        @DisplayName("Should detect byte instruction used with 16-bit or segment registers")
        void testByteInstructionWithWordRegisters()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "v: .BYTE 1",
                    ".SECT .TEXT",
                    "main:",
                    "    MOVB AX, BX",
                    "    MOVB AL, BX",
                    "    MOVB AX, BL",
                    "    ADDB AX, 1",
                    "    ADCB AX, 1",
                    "    SUBB [v], BX",
                    "    SBBB CX, 1",
                    "    CMPB CX, 0",
                    "    ANDB AX, 0xFF",
                    "    ORB BX, 1",
                    "    XORB DX, DX",
                    "    MULB AX",
                    "    DIVB BX",
                    "    INCB AX",
                    "    DECB BX",
                    "    NOTB CX",
                    "    MOVB DS, AL"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertTrue(errors.size() >= 17, "All byte instructions with non-8-bit registers should error: " + errors);
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("Byte instruction requires byte register")));
        }

        @Test
        @DisplayName("Should accept all valid 8-bit byte-suffixed instructions")
        void testValidByteSuffixedInstructions()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "v: .BYTE 1",
                    ".SECT .TEXT",
                    "main:",
                    "    INCB AH",
                    "    INCB (v)",
                    "    DECB BL",
                    "    NOTB CL",
                    "    ANDB AL, 0x0F",
                    "    ORB BL, CL",
                    "    ADCB AL, 1",
                    "    SBBB AL, (v)"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should detect register width mismatches in 2-operand instructions")
        void testMixedRegisterWidths()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, BL",
                    "    MOV AL, BX",
                    "    ADD AX, CL",
                    "    SUB BL, DX",
                    "    CMP AH, CX",
                    "    AND AX, BL",
                    "    OR AL, BX",
                    "    XOR AX, AL"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(8, errors.size(), "All mixed 8-bit/16-bit register pairs should error: " + errors);
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("Operand size mismatch")));
        }

        @Test
        @DisplayName("Should allow consistent 8-bit operations with generic mnemonics")
        void testValid8BitGenericInstructions()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "v: .BYTE 1",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AL, BL",
                    "    MOV AL, 42",
                    "    MOV [v], AL",
                    "    ADD AL, BH",
                    "    XOR AH, AH",
                    "    CMP AL, 0",
                    "    INC BL",
                    "    DEC CL",
                    "    NOT DL",
                    "    MUL AL",
                    "    DIV BL"
            );

            assertTrue(analyzeErrors(code).isEmpty(), "Valid 8-bit ops should have no errors");
        }

        @Test
        @DisplayName("Should enforce 16-bit and segment register rules for PUSH and POP")
        void testPushPopRegisterRules()
        {
            String validCode = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    PUSH AX",
                    "    PUSH CS",
                    "    PUSH DS",
                    "    POP AX",
                    "    POP DS",
                    "    POP ES",
                    "    POP SS"
            );
            assertTrue(analyzeErrors(validCode).isEmpty());

            String invalidCode = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    PUSH AL",
                    "    POP BL",
                    "    POP CS"
            );
            List<SemanticError> errors = analyzeErrors(invalidCode);
            assertEquals(3, errors.size(), "PUSH AL, POP BL, POP CS should all error: " + errors);
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("CS cannot be the destination of POP")));
        }

        @Test
        @DisplayName("Should enforce segment register rules for MOV and ALU instructions")
        void testSegmentRegisterRules()
        {
            String validCode = codeWritten(
                    ".SECT .DATA",
                    "v: .SPACE 2",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, CS",
                    "    MOV AX, DS",
                    "    MOV DS, AX",
                    "    MOV ES, [v]",
                    "    MOV [v], SS"
            );
            assertTrue(analyzeErrors(validCode).isEmpty());

            String invalidCode = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV CS, AX",
                    "    MOV DS, ES",
                    "    MOV DS, 0x1000",
                    "    MOV AL, DS",
                    "    MOV DS, AL",
                    "    ADD DS, AX",
                    "    CMP AX, ES",
                    "    INC DS",
                    "    MUL SS"
            );
            List<SemanticError> errors = analyzeErrors(invalidCode);
            assertEquals(9, errors.size(), "All illegal segment register uses should error: " + errors);
        }

        @Test
        @DisplayName("Should reject segment registers as the second operand of ALU and logic instructions")
        void testSegmentRegisterAsSecondAluOperand()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    ADD AX, DS",
                    "    SUB BX, CS",
                    "    XOR CX, SS",
                    "    OR DX, ES",
                    "    ADC AX, DS",
                    "    SBB BX, ES"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(6, errors.size(), "Expected 6 segment register errors: " + errors);
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("Segment register")));
        }
    }

    @Nested
    @DisplayName("Memory Addressing Validation")
    class MemoryAddressingTests
    {
        @Test
        @DisplayName("Should accept all valid 8088 and as88 memory addressing modes")
        void testValidMemoryAddressingModes()
        {
            String code = codeWritten(
                    "! as88 and Intel memory addressing",
                    ".SECT.DATA",
                    "arr: .BYTE 1, 2, 3, 4",
                    ".SECT.TEXT",
                    "main:",
                    "    MOV AX, [BX]",
                    "    MOV AX, (BX)",
                    "    MOV AX, [BP-2]",
                    "    MOV AX, [BP - 2]",
                    "    MOV AX, 8(BP) ! stack parameter",
                    "    MOV AX, -2(BP)",
                    "    MOV AX, 8[BP]",
                    "    MOV AX, [SI+4]",
                    "    MOV AX, [DI]",
                    "    MOV AX, [BX+SI]",
                    "    MOV AX, (BX)(SI)",
                    "    MOV AX, [BX][SI]",
                    "    MOV AX, 4(BX)(DI)",
                    "    MOV AX, -4(BP)(SI)",
                    "    MOV AX, arr(BX)",
                    "    MOV AX, arr+2(BX)(SI)",
                    "    MOV AX, arr-1(SI)",
                    "    MOV AX, [BX+DI+8]",
                    "    MOV AX, [BP+SI-4]",
                    "    MOV AX, [BP+DI]",
                    "    MOV AX, [SI+BX]",
                    "    MOV AX, [arr]",
                    "    MOV AX, (arr)",
                    "    MOV AX, [arr+2]",
                    "    MOV AX, [arr-1]",
                    "    MOV AX, [arr+BX+2]",
                    "    MOV AX, [BX+SI+arr]",
                    "    MOV AX, [0x1000]"
            );

            assertTrue(analyzeErrors(code).isEmpty(), "Valid addressing modes should have no errors");
            assertTrue(analyzeWarnings(code).isEmpty(), "Referenced label arr should have no warnings");
        }

        @Test
        @DisplayName("Should reject invalid registers and register pairs in bracket and as88 memory expressions")
        void testInvalidMemoryRegisters()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, [AX]",
                    "    MOV AX, [CX]",
                    "    MOV AX, [DX]",
                    "    MOV AX, [SP]",
                    "    MOV AX, [AL]",
                    "    MOV AX, [DS]",
                    "    MOV AX, [BX+BP]",
                    "    MOV AX, [SI+DI]",
                    "    MOV AX, [BX+BX]",
                    "    MOV AX, 8(AX)",
                    "    MOV AX, (AX)(SI)",
                    "    MOV AX, (BX)(BP)",
                    "    MOV AX, (SI)(DI)",
                    "    MOV AX, 4(AL)(SI)"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(14, errors.size(), "All invalid memory addressing modes should error: " + errors);
        }

        @Test
        @DisplayName("Should detect undefined symbols, code labels, and negative direct addresses in memory")
        void testInvalidMemorySymbolsAndAddresses()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, [missing]",
                    "    MOV AX, (missing2)",
                    "    MOV AX, missing3(BP)",
                    "    MOV AX, [main]",
                    "    MOV AX, main(BX)",
                    "    MOV AX, [-4]"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(6, errors.size(), "Expected 6 memory errors: " + errors);
            assertTrue(errors.get(0).getMessage().contains("missing"));
            assertTrue(errors.get(0).getLine() > 0);
            assertTrue(errors.get(2).getMessage().contains("missing3"));
            assertTrue(errors.get(3).getMessage().contains("code label"));
            assertTrue(errors.get(4).getMessage().contains("code label"));
            assertTrue(errors.get(5).getMessage().contains("cannot be negative"));
        }

        @Test
        @DisplayName("Should warn when direct memory address exceeds 20-bit address space")
        void testDirectAddressExceeds20BitWarning()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, [0x100000]"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).stream().anyMatch(w -> w.getMessage().contains("20-bit address space")));
        }

        @Test
        @DisplayName("Should warn when memory displacement exceeds 16-bit range")
        void testMemoryDisplacementExceeds16BitWarning()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, [BX+70000]",
                    "    MOV BX, 70000(BP)"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertEquals(2, analyzeWarnings(code).stream()
                    .filter(w -> w.getMessage().contains("Memory displacement")).count());
        }
    }

    @Nested
    @DisplayName("Symbols, Labels, Constants, and Sections")
    class SymbolAndSectionTests
    {
        @Test
        @DisplayName("Should detect undefined label references once with line info")
        void testUndefinedLabelReference()
        {
            String invalidCode = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, 0x1000",
                    "    JMP nonexistent_label"
            );

            List<SemanticError> errors = analyzeErrors(invalidCode);
            assertEquals(1, errors.size(), "Should report undefined label once, not twice: " + errors);
            assertTrue(errors.get(0).getMessage().contains("nonexistent_label"));
            assertEquals(4, errors.get(0).getLine());
        }

        @Test
        @DisplayName("Should enforce case sensitivity and suggest matching casing")
        void testCaseSensitivitySuggestion()
        {
            String code = codeWritten(
                    "MyConst = 10",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, myconst",
                    "    JMP LoopStart",
                    "loopStart:",
                    "    RET"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(2, errors.size(), "Case mismatches should be errors: " + errors);
            assertTrue(errors.get(0).getMessage().contains("did you mean 'MyConst'"));
            assertTrue(errors.get(1).getMessage().contains("did you mean 'loopStart'"));
        }

        @Test
        @DisplayName("Should detect duplicate labels, duplicate constants, and label-constant collisions")
        void testDuplicateSymbols()
        {
            String code = codeWritten(
                    "max_count = 10",
                    "max_count = 20",
                    ".SECT .TEXT",
                    "label1:",
                    "    MOV AX, max_count",
                    "label1:",
                    "max_count:",
                    "    RET"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(3, errors.size(), "Expected 3 duplicate symbol errors: " + errors);
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("already defined")));
        }

        @Test
        @DisplayName("Should reject invalid jump/call targets and code labels used as values")
        void testCrossSectionSymbolMisuse()
        {
            String code = codeWritten(
                    "EXIT = 1",
                    ".SECT .DATA",
                    "msg: .ASCII \"hi\\0\"",
                    ".SECT .TEXT",
                    "main:",
                    "    JMP EXIT",
                    "    CALL msg",
                    "    JMP AX",
                    "    JMP 100",
                    "    JMP [msg]",
                    "    JMP main + 1",
                    "    MOV AX, helper",
                    "    PUSH helper",
                    "helper:",
                    "    RET"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(8, errors.size(), "Expected 8 symbol-kind misuse errors: " + errors);
        }

        @Test
        @DisplayName("Should warn about jump instructions outside .TEXT section")
        void testJumpInstructionsOutsideTextSection()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "JMP label1",
                    ".SECT .TEXT",
                    "label1:",
                    "    RET"
            );

            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream()
                    .anyMatch(w -> w.getMessage().contains("Jump/call instruction used outside .TEXT section")));
        }

        @Test
        @DisplayName("Should warn about unreferenced labels with exact line numbers")
        void testUnreferencedLabels()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, 0x1000",
                    "    JMP used_label",
                    "used_label:",
                    "    MOV BX, AX",
                    "    RET",
                    "unused_label:",
                    "    MOV CX, AX",
                    "    RET"
            );

            List<SemanticWarning> warnings = analyzeWarnings(code);
            SemanticWarning warning = warnings.stream()
                    .filter(w -> w.getMessage().contains("defined but never referenced")
                            && w.getMessage().contains("unused_label"))
                    .findFirst()
                    .orElse(null);

            assertNotNull(warning, "Should warn about unreferenced label 'unused_label'");
            assertEquals(8, warning.getLine(), "Warning should point to declaration line of unused_label");
            assertFalse(warnings.stream().anyMatch(w -> w.getMessage().contains("'main'")),
                    "Entry label 'main' should not trigger unreferenced warning");
        }

        @Test
        @DisplayName("Should warn when instructions appear without sections without failing")
        void testNoSectionDefined()
        {
            String codeWithoutSections = codeWritten(
                    "main:",
                    "    MOV AX, 0x1000",
                    "    RET"
            );

            assertTrue(analyzeErrors(codeWithoutSections).isEmpty());
            assertFalse(analyzeWarnings(codeWithoutSections).isEmpty());
        }

        @Test
        @DisplayName("Should accept all 34 jump, call, and loop mnemonics targeting a .TEXT label")
        void testAllJumpCallLoopAliasesValid()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    JE t", "    JZ t", "    JNE t", "    JNZ t",
                    "    JL t", "    JNGE t", "    JLE t", "    JNG t",
                    "    JG t", "    JNLE t", "    JGE t", "    JNL t",
                    "    JB t", "    JNAE t", "    JBE t", "    JNA t",
                    "    JA t", "    JNBE t", "    JAE t", "    JNB t",
                    "    JS t", "    JNS t", "    JO t", "    JNO t",
                    "    JP t", "    JPE t", "    JNP t", "    JPO t",
                    "    JC t", "    JNC t", "    JCXZ t", "    LOOP t",
                    "    CALL t", "    JMP t",
                    "t:",
                    "    RET"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should warn when non-jump instructions appear in .DATA or .BSS")
        void testNonJumpInstructionOutsideTextSectionWarning()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "    MOV AX, 1",
                    ".SECT .BSS",
                    "    INC BX"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertEquals(2, analyzeWarnings(code).stream()
                    .filter(w -> w.getMessage().contains("used outside .TEXT section")).count());
        }

        @Test
        @DisplayName("Should support multiple .TEXT sections and forward .DATA/.BSS references")
        void testMultipleTextSectionsAndForwardDataRefs()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    MOVB AL, [item]",
                    "    MOVB [slot], AL",
                    "    CALL part2",
                    "    HLT",
                    ".SECT .DATA",
                    "item: .BYTE 7",
                    ".SECT .BSS",
                    "slot: .SPACE 1",
                    ".SECT .TEXT",
                    "part2:",
                    "    RET"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }
    }

    @Nested
    @DisplayName("Directives, Numeric Validation, and Reachability")
    class DirectivesAndFlowTests
    {
        @Test
        @DisplayName("Should validate .SPACE size and .BYTE values")
        void testDirectiveValidation()
        {
            String invalidCode = codeWritten(
                    ".SECT .DATA",
                    "badByte: .BYTE 99999999999999",
                    ".SECT .BSS",
                    "negBuf: .SPACE -5",
                    "hugeBuf: .SPACE 2000000"
            );

            List<SemanticError> errors = analyzeErrors(invalidCode);
            assertEquals(3, errors.size(), "Expected 3 directive errors: " + errors);

            String warningCode = codeWritten(
                    ".SECT .DATA",
                    "truncByte: .BYTE 300",
                    "zeroBuf: .SPACE 0",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV BX, truncByte",
                    "    MOV CX, zeroBuf",
                    "    RET"
            );
            assertTrue(analyzeErrors(warningCode).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(warningCode);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("exceeds 8-bit range")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("reserves 0 bytes")));
        }

        @Test
        @DisplayName("Should warn on literal division by zero, range truncation, and unreachable code")
        void testWarningsForDivZeroRangeAndUnreachable()
        {
            String code = codeWritten(
                    "ZERO = 0",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AL, 300",
                    "    MOV AX, 70000",
                    "    DIV 0",
                    "    DIVB ZERO",
                    "    HLT",
                    "    MOV AX, 1",
                    "    MOV BX, 2"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("exceeds 8-bit range")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("exceeds 16-bit range")));
            assertEquals(2, warnings.stream().filter(w -> w.getMessage().contains("Division by zero")).count());
            assertEquals(1, warnings.stream().filter(w -> w.getMessage().contains("Unreachable instruction")).count(),
                    "Should emit one unreachable warning per dead block");
        }

        @Test
        @DisplayName("Should detect integer overflow in constants and immediates")
        void testIntegerOverflow()
        {
            String code = codeWritten(
                    "TOO_BIG = 999999999999999",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AX, 999999999999999"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(2, errors.size(), "Expected overflow errors for constant and immediate: " + errors);
        }

        @Test
        @DisplayName("Should evaluate constant expressions for range and division-by-zero warnings")
        void testConstantExpressionEvaluation()
        {
            String code = codeWritten(
                    "A = 100",
                    "B = 200",
                    "D = 5",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV AL, A + B",
                    "    DIV D - 5"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("exceeds 8-bit range")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Division by zero")));
        }

        @Test
        @DisplayName("Should warn on directives placed in wrong sections")
        void testDirectivesInWrongSections()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "a: .BYTE 1",
                    "b: .SPACE 2",
                    ".SECT .BSS",
                    "c: .BYTE 2",
                    "d: .ASCII \"x\""
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains(".BYTE directive should be in .DATA")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains(".SPACE directive should be in .DATA or .BSS")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains(".ASCII directive should be in .DATA")));
        }

        @Test
        @DisplayName("Should warn on data directives without labels and data labels without directives")
        void testUnlabeledDirectivesAndOrphanDataLabels()
        {
            String code = codeWritten(
                    ".SECT .DATA",
                    "orphan_data:",
                    "    .BYTE 1, 2",
                    "    .ASCII \"hi\"",
                    ".SECT .BSS",
                    "orphan_bss:",
                    "    .SPACE 4",
                    ".SECT .TEXT",
                    "main:",
                    "    MOV BX, orphan_data",
                    "    MOV CX, orphan_bss",
                    "    RET"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("has no data directive")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains(".BYTE directive has no label")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains(".ASCII directive has no label")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains(".SPACE directive has no label")));
        }

        @Test
        @DisplayName("Should reset reachability at labels after JMP or RET")
        void testReachabilityResetAtLabel()
        {
            String code = codeWritten(
                    ".SECT .TEXT",
                    "main:",
                    "    JMP target",
                    "    MOV AX, 1",
                    "target:",
                    "    RET",
                    "    MOV BX, 2"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertEquals(2, warnings.stream().filter(w -> w.getMessage().contains("Unreachable instruction")).count());
        }

        @Test
        @DisplayName("Should reset state cleanly when reusing an analyzer instance")
        void testAnalyzerReusability()
        {
            ASM8088SemanticAnalyzer analyzer = new ASM8088SemanticAnalyzer();

            ASM8088ParseResult bad = parserHelper.parseString(codeWritten(".SECT .TEXT", "POP"));
            analyzer.analyze(bad.getProgramContext());
            assertTrue(analyzer.hasErrors());

            ASM8088ParseResult good = parserHelper.parseString(codeWritten(".SECT .TEXT", "main:", "    NOP"));
            analyzer.analyze(good.getProgramContext());
            assertFalse(analyzer.hasErrors());
            assertFalse(analyzer.hasWarnings());
        }

        @Test
        @DisplayName("Should validate a complete as88 program with ! comments, disp(BP), (BX)(SI), and INCB cleanly")
        void testCompleteAs88ProgramClean()
        {
            String code = codeWritten(
                    "_EXIT = 1",
                    ".SECT.TEXT",
                    "main:",
                    "    ! invoke subroutine with vector and length",
                    "    PUSH v1",
                    "    PUSH s-v1",
                    "    CALL worker",
                    "    PUSH 0",
                    "    PUSH _EXIT",
                    "    SYS",
                    "worker:",
                    "    PUSH BP",
                    "    MOV BP, SP",
                    "    MOV BX, 6(BP) ! v1",
                    "    MOV CX, 4(BP) ! cnt",
                    "    MOV SI, 0",
                    "loop_body:",
                    "    MOVB AL, (BX)(SI)",
                    "    INCB AL",
                    "    MOVB (BX)(SI), AL",
                    "    INC SI",
                    "    LOOP loop_body",
                    "    MOV SP, BP",
                    "    POP BP",
                    "    RET",
                    ".SECT.DATA",
                    "v1: .BYTE 1, 2, 3",
                    "s: .ASCII \"%d \\0\""
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }
    }

    private List<SemanticError> analyzeErrors(String code)
    {
        ASM8088ParseResult result = parserHelper.parseString(code);
        assertTrue(result.getParserErrors().isEmpty(),
                "Expected no parser errors in semantic test, got: " + result.getParserErrors());
        return result.getSemanticErrors();
    }

    private List<SemanticWarning> analyzeWarnings(String code)
    {
        ASM8088ParseResult result = parserHelper.parseString(code);
        assertTrue(result.getParserErrors().isEmpty(),
                "Expected no parser errors in semantic test, got: " + result.getParserErrors());
        return result.getSemanticWarnings();
    }
}
