package xyz.atom7.semantic;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import xyz.atom7.api.parser.semantic.SemanticError;
import xyz.atom7.api.parser.semantic.SemanticWarning;
import xyz.atom7.parser.ijvm.IJVMParseResult;
import xyz.atom7.parser.ijvm.IJVMParserHelper;
import xyz.atom7.parser.ijvm.semantic.IJVMSemanticAnalyzer;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static xyz.atom7.Utils.codeWritten;

/**
 * Comprehensive tests for the IJVM semantic analyzer.
 */
public class IJVMSemanticAnalyzerTest
{
    private IJVMParserHelper parserHelper;

    @BeforeEach
    void setUp()
    {
        parserHelper = new IJVMParserHelper();
    }

    @Test
    @DisplayName("Valid program should have no semantic errors")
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
                "LDC_W OBJREF",
                "ILOAD x",
                "ILOAD y",
                "INVOKEVIRTUAL add",
                "OUT",
                "HALT",
                ".end-main",
                "",
                ".method add(a, b)",
                "ILOAD a",
                "ILOAD b",
                "IADD",
                "IRETURN",
                ".end-method"
        );

        assertTrue(analyzeErrors(validCode).isEmpty());
        assertTrue(analyzeWarnings(validCode).isEmpty());
    }

    @Test
    @DisplayName("Valid program with comments should have no errors")
    public void testCommentsAllowed()
    {
        String validCode = codeWritten(
                "// My program",
                "",
                ".constant ; This is a comment",
                "OBJREF 10 // Another comment",
                ".end-constant",
                "",
                ".main ; Main block",
                ".var ; Variables",
                "x ; Variable x",
                ".end-var",
                "BIPUSH 5 ; Push 5",
                "ISTORE x ; Store to x",
                ".end-main",
                "",
                ".method add(a, b) ; Method with two params",
                "ILOAD a ; Load a",
                "ILOAD b ; Load b",
                "IADD // Add them",
                "IRETURN // Return result",
                ".end-method ; End of method"
        );

        assertTrue(analyzeErrors(validCode).isEmpty());
    }

    @Test
    @DisplayName("All bundled IJVM example files should parse and validate without errors")
    public void testAllExampleFiles() throws IOException
    {
        URL resourceUrl = getClass().getClassLoader().getResource("examples/ijvm");
        assertNotNull(resourceUrl, "Examples directory examples/ijvm not found in resources");

        File dir = new File(resourceUrl.getFile());
        File[] files = dir.listFiles((d, name) -> name.endsWith(".jas"));
        assertNotNull(files);
        assertEquals(15, files.length, "Expected 15 bundled IJVM example files");

        for (File file : files)
        {
            IJVMParseResult result = parserHelper.parseFile(file.getAbsolutePath());
            assertTrue(result.getParserErrors().isEmpty(),
                    "Example " + file.getName() + " should have no parser errors: " + result.getParserErrors());
            assertTrue(result.getSemanticErrors().isEmpty(),
                    "Example " + file.getName() + " should have no semantic errors: " + result.getSemanticErrors());
        }
    }

    @Nested
    @DisplayName("Declarations, Scoping, and Namespaces")
    class DeclarationTests
    {
        @Test
        @DisplayName("Should detect duplicate variable declaration")
        void testDuplicateVariableError()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    "x",
                    ".end-var",
                    "BIPUSH 5",
                    "ISTORE x",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("already defined"));
        }

        @Test
        @DisplayName("Should detect variable conflicting with method parameter and duplicate parameters")
        void testParameterConflicts()
        {
            String code = codeWritten(
                    ".main",
                    ".end-main",
                    ".method f(a, a)",
                    ".var",
                    "a",
                    ".end-var",
                    "ILOAD a",
                    "IRETURN",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(2, errors.size(), "Expected duplicate param and .var conflict errors: " + errors);
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("Duplicate parameter")));
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("conflicts with a method parameter")));
        }

        @Test
        @DisplayName("Should detect .var blocks after instructions or labels, and multiple .var blocks")
        void testVarBlockPlacementAndCount()
        {
            String afterInstr = codeWritten(
                    ".main",
                    "BIPUSH 5",
                    ".var",
                    "x",
                    ".end-var",
                    "ISTORE x",
                    ".end-main"
            );
            List<SemanticError> afterInstrErrors = analyzeErrors(afterInstr);
            assertTrue(afterInstrErrors.stream()
                    .anyMatch(e -> e.getMessage().contains("var blocks must be defined at the top")));

            String afterLabel = codeWritten(
                    ".main",
                    "start:",
                    ".var",
                    "x",
                    ".end-var",
                    "BIPUSH 1",
                    "ISTORE x",
                    ".end-main"
            );
            List<SemanticError> afterLabelErrors = analyzeErrors(afterLabel);
            assertTrue(afterLabelErrors.stream()
                    .anyMatch(e -> e.getMessage().contains("var blocks must be defined at the top")));

            String multipleVarBlocks = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    ".var",
                    "y",
                    ".end-var",
                    "BIPUSH 1",
                    "ISTORE x",
                    "BIPUSH 2",
                    "ISTORE y",
                    ".end-main"
            );
            List<SemanticError> multiErrors = analyzeErrors(multipleVarBlocks);
            assertEquals(1, multiErrors.size());
            assertTrue(multiErrors.get(0).getMessage().contains("Only one .var block is allowed"));
        }

        @Test
        @DisplayName("Should detect duplicate constants case-insensitively and allow case-insensitive LDC_W")
        void testConstantCaseInsensitivity()
        {
            String valid = codeWritten(
                    ".constant",
                    "endline 0x3b",
                    ".end-constant",
                    ".main",
                    "LDC_W ENDLINE",
                    "OUT",
                    ".end-main"
            );
            assertTrue(analyzeErrors(valid).isEmpty());
            assertTrue(analyzeWarnings(valid).isEmpty());

            String duplicate = codeWritten(
                    ".constant",
                    "endline 0x3b",
                    "ENDLINE 0x3b",
                    ".end-constant",
                    ".main",
                    ".end-main"
            );
            List<SemanticError> errors = analyzeErrors(duplicate);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("already defined"));
        }

        @Test
        @DisplayName("Should reject method named main, invoking main, and duplicate methods")
        void testMethodDeclarationRules()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL main",
                    ".end-main",
                    ".method main()",
                    "BIPUSH 0",
                    "IRETURN",
                    ".end-method",
                    ".method foo()",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-method",
                    ".method foo()",
                    "BIPUSH 2",
                    "IRETURN",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(3, errors.size(), "Expected 3 method errors: " + errors);
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("Method cannot be named 'main'")));
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("Cannot invoke 'main'")));
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("Method 'foo' is already defined")));
        }

        @Test
        @DisplayName("Should detect duplicate labels in same scope while allowing same label in different methods")
        void testLabelScopingAndDuplicates()
        {
            String valid = codeWritten(
                    ".main",
                    "done:",
                    "    GOTO done",
                    ".end-main",
                    ".method f()",
                    "done:",
                    "    BIPUSH 1",
                    "    IRETURN",
                    ".end-method"
            );
            assertTrue(analyzeErrors(valid).isEmpty());

            String duplicate = codeWritten(
                    ".main",
                    "loop:",
                    "    NOP",
                    "loop:",
                    "    GOTO loop",
                    ".end-main"
            );
            List<SemanticError> errors = analyzeErrors(duplicate);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("Label 'loop' is already defined"));
        }

        @Test
        @DisplayName("Should keep variable, constant, method, and label namespaces separate with helpful errors")
        void testSeparatedNamespaces()
        {
            String validSharing = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    "sum 10",
                    ".end-constant",
                    ".main",
                    ".var",
                    "sum",
                    ".end-var",
                    "LDC_W OBJREF",
                    "LDC_W sum",
                    "INVOKEVIRTUAL sum",
                    "ISTORE sum",
                    "ILOAD sum",
                    "OUT",
                    ".end-main",
                    ".method sum(x)",
                    "ILOAD x",
                    "IRETURN",
                    ".end-method"
            );
            assertTrue(analyzeErrors(validSharing).isEmpty(),
                    "Separate namespaces should allow reusing names across constant/var/method");

            String wrongKind = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "ILOAD OBJREF",
                    "LDC_W x",
                    "INVOKEVIRTUAL x",
                    "GOTO otherLabel",
                    ".end-main",
                    ".method helper()",
                    "otherLabel:",
                    "    BIPUSH 1",
                    "    IRETURN",
                    ".end-method"
            );
            List<SemanticError> errors = analyzeErrors(wrongKind);
            assertEquals(4, errors.size(), "Expected 4 namespace mismatch errors: " + errors);
            assertTrue(errors.get(0).getMessage().contains("is a constant, not a variable"));
            assertTrue(errors.get(1).getMessage().contains("is a variable, not a constant"));
            assertTrue(errors.get(2).getMessage().contains("is a variable, not a method"));
            assertTrue(errors.get(3).getMessage().contains("defined in 'helper'"));
        }

        @Test
        @DisplayName("Should enforce case sensitivity for variables, methods, and labels with suggestions")
        void testCaseSensitivityForVarsMethodsLabels()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    ".var",
                    "count",
                    ".end-var",
                    "BIPUSH 1",
                    "ISTORE Count",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL Add",
                    "GOTO Start",
                    "start:",
                    "HALT",
                    ".end-main",
                    ".method add()",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(3, errors.size(), "Case mismatches should all be reported: " + errors);
            assertTrue(errors.get(0).getMessage().contains("did you mean 'count'"));
            assertTrue(errors.get(1).getMessage().contains("did you mean 'add'"));
            assertTrue(errors.get(2).getMessage().contains("did you mean 'start'"));
        }

        @Test
        @DisplayName("Should detect undeclared variable in ISTORE and ILOAD")
        void testUndeclaredVariableError()
        {
            String code = codeWritten(
                    ".main",
                    "BIPUSH 5",
                    "ISTORE x",
                    "ILOAD y",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(2, errors.size());
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("not defined")));
        }

        @Test
        @DisplayName("Should detect undeclared method in INVOKEVIRTUAL")
        void testUndeclaredMethodError()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL missingMethod",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("Method 'missingMethod' is not defined"));
        }

        @Test
        @DisplayName("Should detect undeclared constant in LDC_W")
        void testUndeclaredConstantError()
        {
            String code = codeWritten(
                    ".main",
                    "LDC_W MISSING",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("Constant 'MISSING' is not defined"));
        }

        @Test
        @DisplayName("Should detect undefined labels across all jump instructions")
        void testUndefinedLabelsAllJumps()
        {
            String code = codeWritten(
                    ".main",
                    "BIPUSH 1",
                    "IFEQ missing1",
                    "BIPUSH 2",
                    "IFLT missing2",
                    "BIPUSH 3",
                    "BIPUSH 4",
                    "IF_ICMPEQ missing3",
                    "GOTO missing4",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(4, errors.size());
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("not defined in this scope")));
        }

        @Test
        @DisplayName("Should warn when two methods differ only in case")
        void testMethodNearCaseCollisionWarning()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL foo",
                    "POP",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL Foo",
                    "POP",
                    ".end-main",
                    ".method foo()",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-method",
                    ".method Foo()",
                    "BIPUSH 2",
                    "IRETURN",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).stream()
                    .anyMatch(w -> w.getMessage().contains("differs only in case")));
        }

        @Test
        @DisplayName("Should still validate the body of a duplicate method declaration")
        void testDuplicateMethodBodyStillAnalyzed()
        {
            String code = codeWritten(
                    ".main",
                    ".end-main",
                    ".method f()",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-method",
                    ".method f()",
                    "ILOAD ghost",
                    "IRETURN",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(2, errors.size(), "Expected duplicate method error and undeclared var error: " + errors);
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("already defined")));
            assertTrue(errors.stream().anyMatch(e -> e.getMessage().contains("ghost")));
        }

        @Test
        @DisplayName("Should reject .var block after instructions inside a method")
        void testVarBlockAfterInstructionInMethod()
        {
            String code = codeWritten(
                    ".main",
                    ".end-main",
                    ".method f()",
                    "BIPUSH 1",
                    ".var",
                    "x",
                    ".end-var",
                    "ISTORE x",
                    "ILOAD x",
                    "IRETURN",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("var blocks must be defined at the top"));
        }

        @Test
        @DisplayName("Should reject multiple .var blocks inside a method")
        void testMultipleVarBlocksInMethod()
        {
            String code = codeWritten(
                    ".main",
                    ".end-main",
                    ".method f()",
                    ".var",
                    "x",
                    ".end-var",
                    ".var",
                    "y",
                    ".end-var",
                    "BIPUSH 1",
                    "ISTORE x",
                    "BIPUSH 2",
                    "ISTORE y",
                    "ILOAD x",
                    "ILOAD y",
                    "IADD",
                    "IRETURN",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("Only one .var block is allowed"));
        }

        @Test
        @DisplayName("Should warn on unused constants with declaration line numbers")
        void testUnusedConstantWarning()
        {
            String code = codeWritten(
                    ".constant",
                    "UNUSED_C 42",
                    ".end-constant",
                    ".main",
                    "HALT",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            SemanticWarning warning = analyzeWarnings(code).stream()
                    .filter(w -> w.getMessage().contains("Constant 'UNUSED_C' is defined but never referenced"))
                    .findFirst().orElse(null);
            assertNotNull(warning);
            assertEquals(2, warning.getLine());
        }

        @Test
        @DisplayName("Should warn on unused methods with declaration line numbers")
        void testUnusedMethodWarning()
        {
            String code = codeWritten(
                    ".main",
                    "HALT",
                    ".end-main",
                    ".method helper()",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            SemanticWarning warning = analyzeWarnings(code).stream()
                    .filter(w -> w.getMessage().contains("Method 'helper' is defined but never called"))
                    .findFirst().orElse(null);
            assertNotNull(warning);
            assertEquals(4, warning.getLine());
        }

        @Test
        @DisplayName("Should warn on unused labels with declaration line numbers")
        void testUnusedLabelWarning()
        {
            String code = codeWritten(
                    ".main",
                    "orphan:",
                    "HALT",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            SemanticWarning warning = analyzeWarnings(code).stream()
                    .filter(w -> w.getMessage().contains("Label 'orphan' is defined but never referenced"))
                    .findFirst().orElse(null);
            assertNotNull(warning);
            assertEquals(2, warning.getLine());
        }

        @Test
        @DisplayName("Should distinguish never-used variables from assigned-but-never-read variables")
        void testUnusedAndWriteOnlyVariables()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "never_used",
                    "write_only",
                    ".end-var",
                    "BIPUSH 5",
                    "ISTORE write_only",
                    "HALT",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("'never_used' is declared but never used")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("'write_only' is assigned but never read")));
        }
    }

    @Nested
    @DisplayName("Control Flow, Reachability, and IRETURN Validation")
    class ControlFlowTests
    {
        @Test
        @DisplayName("Should reject IRETURN inside .main")
        void testIReturnInMain()
        {
            String code = codeWritten(
                    ".main",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("IRETURN cannot be used in .main"));
        }

        @Test
        @DisplayName("Should detect missing IRETURN in empty and non-returning methods")
        void testMissingIReturn()
        {
            String code = codeWritten(
                    ".main",
                    ".end-main",
                    ".method empty()",
                    ".end-method",
                    ".method add(a, b)",
                    "ILOAD a",
                    "ILOAD b",
                    "IADD",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(2, errors.size());
            assertTrue(errors.stream().allMatch(e -> e.getMessage().contains("Method must end with IRETURN")));
        }

        @Test
        @DisplayName("Should detect partial return paths where one branch falls off method end")
        void testPartialReturnPath()
        {
            String code = codeWritten(
                    ".main",
                    ".end-main",
                    ".method partial(x)",
                    "ILOAD x",
                    "IFEQ falloff",
                    "BIPUSH 1",
                    "IRETURN",
                    "falloff:",
                    "BIPUSH 2",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size(), "Expected missing return on falloff path: " + errors);
            assertTrue(errors.get(0).getMessage().contains("Not all control flow paths"));
        }

        @Test
        @DisplayName("Should accept multiple return paths without false unreachable warnings")
        void testMultipleReturnPathsClean()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "BIPUSH 1",
                    "INVOKEVIRTUAL sign",
                    "OUT",
                    "HALT",
                    ".end-main",
                    ".method sign(x)",
                    "ILOAD x",
                    "IFLT neg",
                    "BIPUSH 1",
                    "IRETURN",
                    "neg:",
                    "BIPUSH -1",
                    "IRETURN",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty(),
                    "Label after IRETURN is reachable via branch and should produce no warnings: " + analyzeWarnings(code));
        }

        @Test
        @DisplayName("Should warn on genuinely unreachable code")
        void testUnreachableCodeWarning()
        {
            String code = codeWritten(
                    ".main",
                    "GOTO end",
                    "BIPUSH 1",
                    "BIPUSH 2",
                    "end:",
                    "HALT",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertEquals(1, warnings.stream().filter(w -> w.getMessage().contains("Unreachable code")).count());
        }

        @Test
        @DisplayName("Should warn rather than error when a method always exits via HALT or ERR")
        void testMethodExitingViaHaltOrErr()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL die",
                    "POP",
                    ".end-main",
                    ".method die()",
                    "ERR",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).stream()
                    .anyMatch(w -> w.getMessage().contains("never executes IRETURN")));
        }

        @Test
        @DisplayName("Should warn rather than error when a method loops forever without falling off")
        void testMethodInfiniteLoop()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL spin",
                    "POP",
                    ".end-main",
                    ".method spin()",
                    "again:",
                    "GOTO again",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).stream()
                    .anyMatch(w -> w.getMessage().contains("never executes IRETURN")));
        }

        @Test
        @DisplayName("Should report Method must end with IRETURN when only IRETURN is unreachable")
        void testMethodWithOnlyDeadIReturn()
        {
            String code = codeWritten(
                    ".main",
                    ".end-main",
                    ".method bad()",
                    "GOTO end",
                    "BIPUSH 1",
                    "IRETURN",
                    "end:",
                    "NOP",
                    ".end-method"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("Method must end with IRETURN"));
        }

        @Test
        @DisplayName("Should warn on unreachable code after HALT and ERR")
        void testUnreachableAfterHaltAndErr()
        {
            String code = codeWritten(
                    ".main",
                    "BIPUSH 1",
                    "IFEQ do_err",
                    "HALT",
                    "NOP",
                    "do_err:",
                    "ERR",
                    "NOP",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertEquals(2, analyzeWarnings(code).stream()
                    .filter(w -> w.getMessage().contains("Unreachable code")).count());
        }

        @Test
        @DisplayName("Should still check undeclared symbols inside unreachable code")
        void testUnreachableCodeChecksUndeclaredSymbols()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "uninit",
                    ".end-var",
                    "HALT",
                    "ILOAD uninit",
                    "ILOAD undeclared",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size(), "Should error only on undeclared variable, not unreachable uninit: " + errors);
            assertTrue(errors.get(0).getMessage().contains("undeclared"));
        }
    }

    @Nested
    @DisplayName("CFG-Aware Definite Assignment")
    class DefiniteAssignmentTests
    {
        @Test
        @DisplayName("Should detect uninitialized variable in ILOAD and IINC")
        void testUninitializedVariable()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    "y",
                    ".end-var",
                    "ILOAD x",
                    "IINC y 1",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(2, errors.size());
            assertTrue(errors.get(0).getMessage().contains("not have been initialized before use"));
            assertTrue(errors.get(1).getMessage().contains("not have been initialized before increment"));
        }

        @Test
        @DisplayName("Should detect variable initialized on only one branch of an if")
        void testConditionalOnlyInitialization()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "BIPUSH 1",
                    "IFEQ skip",
                    "BIPUSH 42",
                    "ISTORE x",
                    "skip:",
                    "ILOAD x",
                    "OUT",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size(), "x is uninitialized when branch is taken: " + errors);
            assertTrue(errors.get(0).getMessage().contains("not have been initialized"));
        }

        @Test
        @DisplayName("Should accept variable initialized on both branches before merge")
        void testBothBranchesInitialization()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "BIPUSH 1",
                    "IFEQ else_branch",
                    "BIPUSH 10",
                    "ISTORE x",
                    "GOTO done",
                    "else_branch:",
                    "BIPUSH 20",
                    "ISTORE x",
                    "done:",
                    "ILOAD x",
                    "OUT",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should accept forward-jump initialization before backward jump to load")
        void testForwardJumpInitialization()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "GOTO init",
                    "use:",
                    "ILOAD x",
                    "OUT",
                    "HALT",
                    "init:",
                    "BIPUSH 65",
                    "ISTORE x",
                    "GOTO use",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should detect variable read in loop before first assignment in loop body")
        void testLoopPostInitializationIsError()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "loop:",
                    "ILOAD x",
                    "POP",
                    "BIPUSH 1",
                    "ISTORE x",
                    "GOTO loop",
                    ".end-main"
            );

            List<SemanticError> errors = analyzeErrors(code);
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).getMessage().contains("not have been initialized"));
        }

        @Test
        @DisplayName("Should treat method parameters as pre-initialized on entry")
        void testMethodParametersPreInitialized()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "BIPUSH 3",
                    "INVOKEVIRTUAL inc",
                    "OUT",
                    "HALT",
                    ".end-main",
                    ".method inc(p)",
                    "IINC p 1",
                    "ILOAD p",
                    "IRETURN",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }
    }

    @Nested
    @DisplayName("CFG-Aware Stack Underflow and Numeric Validation")
    class StackAndNumericTests
    {
        @Test
        @DisplayName("Should warn about stack underflow on empty stack")
        void testStackUnderflowWarning()
        {
            String code = codeWritten(
                    ".main",
                    "IADD",
                    "POP",
                    ".end-main"
            );

            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: IADD")));
        }

        @Test
        @DisplayName("Should warn about insufficient stack values for method call")
        void testInsufficientStackForMethodCall()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 10",
                    ".end-constant",
                    "",
                    ".main",
                    "BIPUSH 5",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL add",
                    ".end-main",
                    "",
                    ".method add(a, b)",
                    "ILOAD a",
                    "ILOAD b",
                    "IADD",
                    "IRETURN",
                    ".end-method"
            );

            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream()
                    .anyMatch(w -> w.getMessage().contains("Not enough values on stack for method call")));
        }

        @Test
        @DisplayName("Should detect stack underflow across branches without bleeding across GOTO")
        void testBranchStackUnderflow()
        {
            String code = codeWritten(
                    ".main",
                    "BIPUSH 1",
                    "GOTO skip",
                    "BIPUSH 2",
                    "skip:",
                    "IADD",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Unreachable code")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: IADD")));
        }

        @Test
        @DisplayName("Should detect stack underflow in a loop that repeatedly pops")
        void testLoopUnderflow()
        {
            String code = codeWritten(
                    ".main",
                    "BIPUSH 1",
                    "BIPUSH 2",
                    "loop:",
                    "POP",
                    "GOTO loop",
                    ".end-main"
            );

            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: POP")));
        }

        @Test
        @DisplayName("Should report integer overflow as error and out-of-byte-range BIPUSH/IINC as warning")
        void testNumericValidation()
        {
            String overflow = codeWritten(
                    ".constant",
                    "HUGE 999999999999999",
                    ".end-constant",
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "BIPUSH 999999999999999",
                    "ISTORE x",
                    "IINC x 999999999999999",
                    ".end-main"
            );
            List<SemanticError> errors = analyzeErrors(overflow);
            assertEquals(3, errors.size(), "Expected 3 integer overflow errors: " + errors);

            String byteRangeWarning = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "BIPUSH 200",
                    "ISTORE x",
                    "IINC x -200",
                    "ILOAD x",
                    "OUT",
                    ".end-main"
            );
            assertTrue(analyzeErrors(byteRangeWarning).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(byteRangeWarning);
            assertEquals(2, warnings.stream().filter(w -> w.getMessage().contains("outside the signed 8-bit byte range")).count());
        }

        @Test
        @DisplayName("Should warn on stack underflow for all stack-consuming instructions")
        void testStackUnderflowAcrossInstructions()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "ISUB",
                    "POP",
                    "IAND",
                    "POP",
                    "IOR",
                    "POP",
                    "SWAP",
                    "POP",
                    "POP",
                    "DUP",
                    "POP",
                    "POP",
                    "OUT",
                    "ISTORE x",
                    "IFEQ done",
                    "IFLT done",
                    "IF_ICMPEQ done",
                    "done:",
                    "ILOAD x",
                    "POP",
                    ".end-main"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            List<SemanticWarning> warnings = analyzeWarnings(code);
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: ISUB")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: IAND")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: IOR")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: SWAP")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: DUP")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: OUT")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: ISTORE")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: IFEQ")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: IFLT")));
            assertTrue(warnings.stream().anyMatch(w -> w.getMessage().contains("Stack underflow: IF_ICMPEQ")));
        }

        @Test
        @DisplayName("Should warn when IRETURN executes on an empty stack")
        void testIReturnEmptyStackUnderflow()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL emptyRet",
                    "POP",
                    ".end-main",
                    ".method emptyRet()",
                    "IRETURN",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).stream()
                    .anyMatch(w -> w.getMessage().contains("Stack underflow: IRETURN")));
        }

        @Test
        @DisplayName("Should require OBJREF even for zero-parameter method calls")
        void testZeroParamMethodRequiresObjref()
        {
            String bad = codeWritten(
                    ".main",
                    "INVOKEVIRTUAL zero",
                    "POP",
                    ".end-main",
                    ".method zero()",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-method"
            );
            assertTrue(analyzeWarnings(bad).stream()
                    .anyMatch(w -> w.getMessage().contains("Not enough values on stack for method call 'zero'")));

            String good = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "INVOKEVIRTUAL zero",
                    "POP",
                    ".end-main",
                    ".method zero()",
                    "BIPUSH 1",
                    "IRETURN",
                    ".end-method"
            );
            assertTrue(analyzeErrors(good).isEmpty());
            assertTrue(analyzeWarnings(good).isEmpty());
        }

        @Test
        @DisplayName("Should analyze recursive method calls without false errors or warnings")
        void testRecursiveMethodCall()
        {
            String code = codeWritten(
                    ".constant",
                    "OBJREF 0",
                    ".end-constant",
                    ".main",
                    "LDC_W OBJREF",
                    "BIPUSH 5",
                    "INVOKEVIRTUAL down",
                    "OUT",
                    "HALT",
                    ".end-main",
                    ".method down(n)",
                    "ILOAD n",
                    "IFEQ base",
                    "LDC_W OBJREF",
                    "ILOAD n",
                    "BIPUSH 1",
                    "ISUB",
                    "INVOKEVIRTUAL down",
                    "IRETURN",
                    "base:",
                    "BIPUSH 0",
                    "IRETURN",
                    ".end-method"
            );

            assertTrue(analyzeErrors(code).isEmpty());
            assertTrue(analyzeWarnings(code).isEmpty());
        }

        @Test
        @DisplayName("Should allow unsigned hex/octal byte literals and warn above 0xFF")
        void testHexAndOctalByteRange()
        {
            String validBytes = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "BIPUSH 0xF2",
                    "ISTORE x",
                    "BIPUSH o377",
                    "POP",
                    "IINC x 0x7F",
                    "ILOAD x",
                    "OUT",
                    ".end-main"
            );
            assertTrue(analyzeErrors(validBytes).isEmpty());
            assertTrue(analyzeWarnings(validBytes).isEmpty());

            String overflowBytes = codeWritten(
                    ".main",
                    "BIPUSH 0x100",
                    "BIPUSH o400",
                    "IADD",
                    "OUT",
                    ".end-main"
            );
            assertTrue(analyzeErrors(overflowBytes).isEmpty());
            assertEquals(2, analyzeWarnings(overflowBytes).stream()
                    .filter(w -> w.getMessage().contains("outside the signed 8-bit byte range")).count());
        }

        @Test
        @DisplayName("Should reset state cleanly when reusing an analyzer instance")
        void testAnalyzerReusability()
        {
            IJVMSemanticAnalyzer analyzer = new IJVMSemanticAnalyzer();

            IJVMParseResult bad = parserHelper.parseString(codeWritten(".main", "ILOAD missing", ".end-main"));
            analyzer.analyze(bad.getProgramContext());
            assertTrue(analyzer.hasErrors());

            IJVMParseResult good = parserHelper.parseString(codeWritten(".main", "NOP", ".end-main"));
            analyzer.analyze(good.getProgramContext());
            assertFalse(analyzer.hasErrors());
            assertFalse(analyzer.hasWarnings());
        }
    }

    private List<SemanticError> analyzeErrors(String code)
    {
        IJVMParseResult result = parserHelper.parseString(code);
        assertTrue(result.getParserErrors().isEmpty(),
                "Expected no parser errors in semantic test, got: " + result.getParserErrors());
        return result.getSemanticErrors();
    }

    private List<SemanticWarning> analyzeWarnings(String code)
    {
        IJVMParseResult result = parserHelper.parseString(code);
        assertTrue(result.getParserErrors().isEmpty(),
                "Expected no parser errors in semantic test, got: " + result.getParserErrors());
        return result.getSemanticWarnings();
    }
}
