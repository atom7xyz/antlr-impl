package xyz.atom7.parser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import xyz.atom7.api.parser.error.ParserError;
import xyz.atom7.parser.asm8088.ASM8088ParseResult;
import xyz.atom7.parser.asm8088.ASM8088ParserHelper;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static xyz.atom7.Utils.codeWritten;

/**
 * Tests for the 8088 assembly parser syntax error detection (30 tests).
 */
public class ASM8088ParserErrorTest
{
    private ASM8088ParserHelper parserHelper;

    @BeforeEach
    void setUp()
    {
        parserHelper = new ASM8088ParserHelper();
    }

    @Test
    @DisplayName("Valid program should have no parser errors")
    public void testValidProgram()
    {
        String validCode = codeWritten(
                ".SECT .TEXT",
                "main:",
                "    MOV AX, 5",
                "    MOV BX, 10",
                "    ADD AX, BX",
                "    RET"
        );

        assertTrue(analyzeCode(validCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid mnemonic")
    public void testInvalidMnemonic()
    {
        String invalidCode = codeWritten(
                ".SECT .TEXT",
                "main:",
                "    INVALID_MNEMONIC AX, BX",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid section directive")
    public void testInvalidSectionDirective()
    {
        String invalidCode = codeWritten(
                ".SECT .INVALID",
                "main:",
                "    MOV AX, 5",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect missing colon in label declaration")
    public void testMissingColonInLabel()
    {
        String invalidCode = codeWritten(
                ".SECT .TEXT",
                "main",
                "    MOV AX, 5",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid memory addressing syntax")
    public void testInvalidMemoryAddressingSyntax()
    {
        String invalidCode = codeWritten(
                ".SECT .TEXT",
                "main:",
                "    MOV AX, [BX",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid constant format")
    public void testInvalidConstantFormat()
    {
        String invalidCode = codeWritten(
                "count = 0xZG",
                ".SECT .TEXT",
                "main:",
                "    MOV AX, count",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid byte directive format")
    public void testInvalidByteDirectiveFormat()
    {
        String invalidCode = codeWritten(
                ".SECT .DATA",
                "data: .BYTE 1, 2, 3,",
                ".SECT .TEXT",
                "main:",
                "    MOV AX, (data)",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid string syntax in ASCII directive")
    public void testInvalidStringSyntax()
    {
        String invalidCode = codeWritten(
                ".SECT .DATA",
                "message: .ASCII \"Hello World",
                ".SECT .TEXT",
                "main:",
                "    MOV AX, (message)",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect multiple errors")
    public void testMultipleErrors()
    {
        String invalidCode = codeWritten(
                ".SECT .INVALID",
                "main",
                "    INVALID_MNEMONIC AX",
                "    MOV",
                "    RET"
        );

        assertTrue(analyzeCode(invalidCode).size() >= 2);
    }

    @Test
    @DisplayName("Should detect invalid number format in constant assignment")
    public void testInvalidNumberFormat()
    {
        String invalidCode = codeWritten(
                "invalid_const = 0xG",
                ".SECT .TEXT",
                "main:",
                "    MOV AX, 0x1000",
                "    RET"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should parse valid code without a trailing newline")
    public void testNoTrailingNewline()
    {
        assertTrue(analyzeCode(".SECT .TEXT\nMOV AX, 1").isEmpty());
    }

    @Test
    @DisplayName("Should parse as88 syntax with ! comments, disp(reg), (reg)(reg), and compact .SECT")
    public void testAs88Syntax()
    {
        String code = codeWritten(
                "! as88 style header comment",
                "_EXIT = 1",
                ".SECT.TEXT",
                "main:",
                "    ! read and process",
                "    PUSH v1",
                "    PUSH s-v1",
                "    CALL fn",
                "    PUSH 0",
                "    PUSH _EXIT",
                "    SYS",
                "fn:",
                "    PUSH BP",
                "    MOV BP, SP",
                "    MOV BX, 6(BP) ! v1 pointer",
                "    MOV CX, 4(BP) ! count",
                "    MOV DI, 0",
                "    MOVB AL, (BX)(DI)",
                "    MOVB (BX)(DI), AL",
                "    MOVB DL, v1(BX)",
                "    MOVB DH, 1(BX)(DI)",
                "    INCB AH",
                "    MOVB (n), AL",
                "    MOV SP, BP",
                "    POP BP",
                "    RET",
                ".SECT.DATA",
                "v1: .BYTE 1, 2, 3 ! vector",
                "s: .ASCII \"%d !ok\\0\"",
                ".SECT.BSS",
                "n: .SPACE 1"
        );

        List<ParserError> errors = analyzeCode(code);
        assertTrue(errors.isEmpty(), "Valid as88 program should have no parser errors: " + errors);
    }

    @Test
    @DisplayName("Valid example programs should have no parser errors")
    public void testAllExampleFiles() throws IOException
    {
        URL resourceUrl = getClass().getClassLoader().getResource("examples/8088");
        assertNotNull(resourceUrl, "Examples directory not found in resources");

        File dir = new File(resourceUrl.getFile());
        File[] list = dir.listFiles((dir1, name) -> name.endsWith(".asm"));
        assertNotNull(list);
        assertEquals(15, list.length, "Expected 15 8088 example files");

        for (File file : list)
        {
            List<ParserError> errors = analyzeCodeFromPath(file.getAbsolutePath());
            assertTrue(errors.isEmpty(), "Example " + file.getName() + " should have no parser errors: " + errors);
        }
    }

    @Test
    @DisplayName("Should reject empty brackets in memory operand")
    public void testEmptyBracketsInMemory()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV AX, []")).isEmpty());
    }

    @Test
    @DisplayName("Should reject empty parentheses in double-paren memory operand")
    public void testEmptyParenthesesInMemory()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOVB (BX)(), AL")).isEmpty());
    }

    @Test
    @DisplayName("Should reject mismatched bracket and closing parenthesis")
    public void testMismatchedBracketAndParen()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV AX, [BX)")).isEmpty());
    }

    @Test
    @DisplayName("Should reject mismatched parenthesis and closing bracket")
    public void testMismatchedParenAndBracket()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV AX, (BX]")).isEmpty());
    }

    @Test
    @DisplayName("Should reject trailing comma in operand list")
    public void testTrailingCommaInOperands()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV AX, BX,")).isEmpty());
    }

    @Test
    @DisplayName("Should reject leading comma in operand list")
    public void testLeadingCommaInOperands()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV , AX")).isEmpty());
    }

    @Test
    @DisplayName("Should reject four operands in operand list")
    public void testFourOperandsSyntaxError()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV AX, BX, CX, DX")).isEmpty());
    }

    @Test
    @DisplayName("Should reject constant assignment missing value")
    public void testMissingAssignmentValue()
    {
        assertFalse(analyzeCode(codeWritten("COUNT =", ".SECT .TEXT", "NOP")).isEmpty());
    }

    @Test
    @DisplayName("Should reject non-numeric constant assignment value")
    public void testNonNumericAssignmentValue()
    {
        assertFalse(analyzeCode(codeWritten("COUNT = foo", ".SECT .TEXT", "NOP")).isEmpty());
    }

    @Test
    @DisplayName("Should reject .SECT directive missing section name")
    public void testMissingSectionName()
    {
        assertFalse(analyzeCode(codeWritten(".SECT", "NOP")).isEmpty());
    }

    @Test
    @DisplayName("Should reject .BYTE directive missing values")
    public void testEmptyByteDirective()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .DATA", "v: .BYTE")).isEmpty());
    }

    @Test
    @DisplayName("Should reject .ASCII directive missing string literal")
    public void testMissingAsciiString()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .DATA", "msg: .ASCII")).isEmpty());
    }

    @Test
    @DisplayName("Should reject .SPACE directive with non-numeric argument")
    public void testNonNumericSpaceDirective()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .BSS", "buf: .SPACE abc")).isEmpty());
    }

    @Test
    @DisplayName("Should reject incomplete arithmetic expression operand")
    public void testIncompleteExpression()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV AX, a +")).isEmpty());
    }

    @Test
    @DisplayName("Should reject double colon in label declaration")
    public void testDoubleColonLabel()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "main::", "NOP")).isEmpty());
    }

    @Test
    @DisplayName("Should reject unexpected symbol token")
    public void testUnexpectedSymbolCharacter()
    {
        assertFalse(analyzeCode(codeWritten(".SECT .TEXT", "MOV AX, @BX")).isEmpty());
    }

    @Test
    @DisplayName("Should accept all comment styles, lowercase syntax, and escaped quotes in strings")
    public void testAllCommentStylesAndEscapedString()
    {
        String code = "// slash comment\r\n"
                + "; semicolon comment\r\n"
                + "! exclamation comment\r\n"
                + ".sect .text\r\n"
                + "main:\r\n"
                + "    mov ax, 017 ! octal\r\n"
                + "    incb al ; byte inc\r\n"
                + "    hlt // end\r\n"
                + ".sect .data\r\n"
                + "msg: .ascii \"say \\\"hi!\\\"\\0\"\r\n";

        List<ParserError> errors = analyzeCode(code);
        assertTrue(errors.isEmpty(), "Should parse without errors: " + errors);
    }

    private List<ParserError> analyzeCode(String code)
    {
        ASM8088ParseResult result = parserHelper.parseString(code);
        return result.getParserErrors();
    }

    private List<ParserError> analyzeCodeFromPath(String filePath) throws IOException
    {
        ASM8088ParseResult result = parserHelper.parseFile(filePath);
        return result.getParserErrors();
    }
}
