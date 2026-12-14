package xyz.atom7.parser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import xyz.atom7.api.parser.error.ParserError;
import xyz.atom7.parser.ijvm.IJVMParseResult;
import xyz.atom7.parser.ijvm.IJVMParserHelper;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static xyz.atom7.Utils.codeWritten;

/**
 * Tests for the IJVM parser syntax error detection (30 tests).
 */
public class IJVMParserErrorTest
{
    private IJVMParserHelper parserHelper;

    @BeforeEach
    void setUp()
    {
        parserHelper = new IJVMParserHelper();
    }

    @Test
    @DisplayName("Valid program should have no parser errors")
    public void testValidProgram()
    {
        String validCode = codeWritten(
                ".constant",
                "OBJREF 10",
                ".end-constant",
                "",
                ".main",
                ".var",
                "x",
                "y",
                ".end-var",
                "BIPUSH 5",
                "ISTORE x",
                "BIPUSH 10",
                "ISTORE y",
                "ILOAD x",
                "ILOAD y",
                "IADD",
                "OUT",
                ".end-main"
        );

        assertTrue(analyzeCode(validCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect missing .end-constant")
    public void testMissingEndConstant()
    {
        String invalidCode = codeWritten(
                ".constant",
                "OBJREF 10",
                ".main",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect missing .end-main")
    public void testMissingEndMain()
    {
        String invalidCode = codeWritten(
                ".main",
                "BIPUSH 5"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid instruction")
    public void testInvalidInstruction()
    {
        String invalidCode = codeWritten(
                ".main",
                "INVALID_INSTRUCTION",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect missing argument for BIPUSH")
    public void testMissingArgumentForInstruction()
    {
        String invalidCode = codeWritten(
                ".main",
                "BIPUSH",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid method declaration syntax")
    public void testInvalidMethodDeclaration()
    {
        String invalidCode = codeWritten(
                ".main",
                ".end-main",
                ".method add a, b",
                "IADD",
                "IRETURN",
                ".end-method"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect unclosed parentheses in method declaration")
    public void testUnclosedParentheses()
    {
        String invalidCode = codeWritten(
                ".main",
                ".end-main",
                ".method add(a, b",
                "IADD",
                "IRETURN",
                ".end-method"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid parameter separator")
    public void testInvalidParameterSeparator()
    {
        String invalidCode = codeWritten(
                ".main",
                ".end-main",
                ".method add(a; b)",
                "IADD",
                "IRETURN",
                ".end-method"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect missing label for jump instruction")
    public void testMissingLabelForJump()
    {
        String invalidCode = codeWritten(
                ".main",
                "BIPUSH 5",
                "IFEQ",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect invalid constant number format")
    public void testInvalidConstantNumberFormat()
    {
        String invalidCode = codeWritten(
                ".constant",
                "OBJREF 0xZG",
                ".end-constant",
                ".main",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect missing colon in label declaration")
    public void testMissingColonInLabel()
    {
        String invalidCode = codeWritten(
                ".main",
                "start",
                "BIPUSH 5",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect nested blocks")
    public void testNestedBlocks()
    {
        String invalidCode = codeWritten(
                ".main",
                ".method inner()",
                "IRETURN",
                ".end-method",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should detect multiple errors")
    public void testMultipleErrors()
    {
        String invalidCode = codeWritten(
                ".main",
                "INVALID_INSTR",
                "BIPUSH",
                ".end-main"
        );

        assertTrue(analyzeCode(invalidCode).size() >= 2);
    }

    @Test
    @DisplayName("Should reject malformed decimal literal like 1-2")
    public void testMalformedDecimalLiteral()
    {
        String invalidCode = codeWritten(
                ".main",
                "BIPUSH 1-2",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should parse valid program without trailing newline")
    public void testNoTrailingNewline()
    {
        assertTrue(analyzeCode(".main\nNOP\n.end-main").isEmpty());
    }

    @Test
    @DisplayName("Valid example programs should have no parser errors")
    public void testAllExampleFiles() throws IOException
    {
        URL resourceUrl = getClass().getClassLoader().getResource("examples/ijvm");
        assertNotNull(resourceUrl, "Examples directory not found in resources");

        File dir = new File(resourceUrl.getFile());
        File[] list = dir.listFiles((dir1, name) -> name.endsWith(".jas"));
        assertNotNull(list);
        assertEquals(15, list.length, "Expected 15 IJVM example files");

        for (File file : list)
        {
            List<ParserError> errors = analyzeCodeFromPath(file.getAbsolutePath());
            assertTrue(errors.isEmpty(), "Example " + file.getName() + " should have no parser errors: " + errors);
        }
    }

    @Test
    @DisplayName("Should reject program missing .main block")
    public void testMissingMainBlock()
    {
        String invalidCode = codeWritten(
                ".constant",
                "OBJREF 0",
                ".end-constant"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should reject unclosed .var block")
    public void testMissingEndVar()
    {
        String invalidCode = codeWritten(
                ".main",
                ".var",
                "x",
                "BIPUSH 1",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should reject unclosed .method block")
    public void testMissingEndMethod()
    {
        String invalidCode = codeWritten(
                ".main",
                ".end-main",
                ".method f()",
                "BIPUSH 1",
                "IRETURN"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should reject ILOAD missing variable argument")
    public void testMissingArgumentForIload()
    {
        assertFalse(analyzeCode(codeWritten(".main", "ILOAD", ".end-main")).isEmpty());
    }

    @Test
    @DisplayName("Should reject ISTORE missing variable argument")
    public void testMissingArgumentForIstore()
    {
        assertFalse(analyzeCode(codeWritten(".main", "ISTORE", ".end-main")).isEmpty());
    }

    @Test
    @DisplayName("Should reject LDC_W missing constant argument")
    public void testMissingArgumentForLdcW()
    {
        assertFalse(analyzeCode(codeWritten(".main", "LDC_W", ".end-main")).isEmpty());
    }

    @Test
    @DisplayName("Should reject INVOKEVIRTUAL missing method argument")
    public void testMissingArgumentForInvokevirtual()
    {
        assertFalse(analyzeCode(codeWritten(".main", "INVOKEVIRTUAL", ".end-main")).isEmpty());
    }

    @Test
    @DisplayName("Should reject IINC missing numeric increment")
    public void testMissingNumberForIinc()
    {
        assertFalse(analyzeCode(codeWritten(".main", "IINC x", ".end-main")).isEmpty());
    }

    @Test
    @DisplayName("Should reject IINC missing variable identifier")
    public void testMissingVariableForIinc()
    {
        assertFalse(analyzeCode(codeWritten(".main", "IINC 5", ".end-main")).isEmpty());
    }

    @Test
    @DisplayName("Should reject unexpected argument on zero-argument instruction")
    public void testExtraArgumentForZeroArgInstruction()
    {
        assertFalse(analyzeCode(codeWritten(".main", "IADD 5", ".end-main")).isEmpty());
    }

    @Test
    @DisplayName("Should reject trailing comma in method parameter list")
    public void testTrailingCommaInMethodParams()
    {
        String invalidCode = codeWritten(
                ".main",
                ".end-main",
                ".method f(a,)",
                "ILOAD a",
                "IRETURN",
                ".end-method"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should reject constant declaration missing numeric value")
    public void testConstantMissingValue()
    {
        String invalidCode = codeWritten(
                ".constant",
                "OBJREF",
                ".end-constant",
                ".main",
                ".end-main"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should reject .constant block appearing after .main")
    public void testConstantBlockAfterMain()
    {
        String invalidCode = codeWritten(
                ".main",
                ".end-main",
                ".constant",
                "OBJREF 0",
                ".end-constant"
        );

        assertFalse(analyzeCode(invalidCode).isEmpty());
    }

    @Test
    @DisplayName("Should parse lowercase mnemonics, hex/octal/negative literals, and hyphenated labels")
    public void testLowercaseAndAllNumberFormats()
    {
        String validCode = codeWritten(
                ".constant",
                "hex_val 0x1A",
                "oct_val o17",
                "neg_val -5",
                ".end-constant",
                ".main",
                "    bipush -12",
                "    ldc_w hex_val",
                "    ldc_w oct_val",
                "    ldc_w neg_val",
                "    iadd",
                "    goto end-loop",
                "end-loop:",
                "    halt",
                ".end-main"
        );

        List<ParserError> errors = analyzeCode(validCode);
        assertTrue(errors.isEmpty(), "Should parse cleanly: " + errors);
    }

    private List<ParserError> analyzeCode(String code)
    {
        IJVMParseResult result = parserHelper.parseString(code);
        return result.getParserErrors();
    }

    private List<ParserError> analyzeCodeFromPath(String filePath) throws IOException
    {
        IJVMParseResult result = parserHelper.parseFile(filePath);
        return result.getParserErrors();
    }
}
