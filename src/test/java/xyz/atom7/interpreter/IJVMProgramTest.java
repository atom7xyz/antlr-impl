package xyz.atom7.interpreter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import xyz.atom7.interpreter.ijvm.IJVMInstruction;
import xyz.atom7.interpreter.ijvm.IJVMProgram;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.Permission;
import java.util.Stack;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static xyz.atom7.Utils.codeWritten;

public class IJVMProgramTest
{
    private IJVMProgram<IJVMInstruction> program;

    @BeforeEach
    void setUp()
    {
        program = new IJVMProgram<>();
    }

    /**
     * Provides test cases for IJVM example files.
     * Each test case contains: test name, file name, input values, expected output
     */
    static Stream<Arguments> ijvmTestCases()
    {
        return Stream.of(
            Arguments.of("ijvm_test_0_(13-06-2023) - x=1,y=2,z=3 -> 0",
                "ijvm_test_0_(13-06-2023).jas", "1,2,3", "0"),
                
            Arguments.of("ijvm_test_0_(13-06-2022) - x=0,y=3,z=2 -> 6",
                "ijvm_test_0_(13-06-2022).jas", "0,3,2", "6"),
                
            Arguments.of("ijvm_test_0_(28-06-2024) - x=15,y=5,z=6 -> 93",
                "ijvm_test_0_(28-06-2024).jas", "15,5,6", "93"),
                
            Arguments.of("ijvm_test_1_(10-02-2023) - x=9,y=1 -> 8", 
                "ijvm_test_1_(10-02-2023).jas", "9,1", "8"),
                
            Arguments.of("ijvm_test_1_(13-06-2023) - x=1,y=2,z=3 -> 19", 
                "ijvm_test_1_(13-06-2023).jas", "1,2,3", "19"),
                
            Arguments.of("ijvm_test_1_(30-04-2021) - x=1,y=2,z=3 -> 2", 
                "ijvm_test_1_(30-04-2021).jas", "1,2,3", "2"),
                
            Arguments.of("ijvm_test_2_(13-06-2023) - x=1,y=2,z=3 -> 33", 
                "ijvm_test_2_(13-06-2023).jas", "1,2,3", "33"),
                
            Arguments.of("ijvm_test_2_(27-06-2022) - a=5,b=3 -> 6", 
                "ijvm_test_2_(27-06-2022).jas", "5,3", "6"),
                
            Arguments.of("ijvm_test_2_(30-04-2021) - x=1,y=3 -> 2", 
                "ijvm_test_2_(30-04-2021).jas", "1,3", "2"),
                
            Arguments.of("ijvm_test_3_(30-04-2021) - x=1,y=2,z=3 -> 4",
                "ijvm_test_3_(30-04-2021).jas", "1,2,3", "4"),

            Arguments.of("ijvm_test_3_(8-05-2024) - x=1,y=2,z=3 -> 11",
                "ijvm_test_3_(8-05-2024).jas", "1,2,3", "11"),

            Arguments.of("ijvm_test_Tanenbaum_(16-02-1999) - self-test -> OK",
                "ijvm_test_Tanenbaum_(16-02-1999).jas", "", "OK"),

            Arguments.of("ijvm_test_factorial - n=5 -> 120",
                "ijvm_test_factorial.jas", "5", "120"),

            Arguments.of("ijvm_test_fibonacci - n=7 -> 13",
                "ijvm_test_fibonacci.jas", "7", "13"),

            Arguments.of("ijvm_test_gcd - gcd(48, 18) -> 6",
                "ijvm_test_gcd.jas", "48,18", "6")
        );
    }

    /**
     * Test runner for IJVM example files that require input and produce output.
     * Uses input redirection and output capture to automate testing.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("ijvmTestCases")
    @DisplayName("IJVM Example Files")
    void testIJVMExampleFiles(String testName, String fileName, String inputs, String expectedOutput)
    {
        // Custom SecurityManager to catch System.exit calls
        SecurityManager originalSecurityManager = System.getSecurityManager();
        System.setSecurityManager(new NoExitSecurityManager());
        
        try {
            // Read the file content
            Path filePath = Paths.get("src/main/resources/examples/ijvm/" + fileName);
            String fileContent = Files.readString(filePath);

            // Prepare input stream if inputs are provided
            InputStream originalIn = System.in;
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            PrintStream originalOut = System.out;
            
            try {
                // Redirect input if needed
                if (inputs != null && !inputs.trim().isEmpty()) {
                    // For IJVM input, we need to simulate entering numbers followed by semicolons (0x3b)
                    StringBuilder inputBuilder = new StringBuilder();
                    String[] inputValues = inputs.split(",");
                    for (String value : inputValues) {
                        // Each number is entered digit by digit, followed by semicolon
                        String trimmedValue = value.trim();
                        for (char digit : trimmedValue.toCharArray()) {
                            inputBuilder.append(digit).append("\n");
                        }
                        inputBuilder.append(";").append("\n"); // semicolon acts as enter (0x3b)
                    }
                    System.setIn(new ByteArrayInputStream(inputBuilder.toString().getBytes()));
                }

                // Capture output
                System.setOut(new PrintStream(outputStream));

                // Create and run the program
                IJVMProgram<IJVMInstruction> testProgram = new IJVMProgram<>();
                testProgram.init(fileContent);
                
                try {
                    testProgram.execute();
                } catch (ExitException e) {
                    // Expected when HALT instruction calls System.exit
                    // This is normal program termination
                }

            } finally {
                // Restore original streams
                System.setIn(originalIn);
                System.setOut(originalOut);
            }

            // Get the captured output and extract just the printed numbers
            String output = outputStream.toString();
            String actualOutput = extractPrintedNumbers(output);
            
            // Compare with expected output
            assertEquals(expectedOutput.trim(), actualOutput.trim(), 
                "Output mismatch for " + testName + ". Full captured output: " + output);

        } catch (Exception e) {
            throw new RuntimeException("Failed to test " + fileName + ": " + e.getMessage(), e);
        } finally {
            // Restore original security manager
            System.setSecurityManager(originalSecurityManager);
        }
    }

    /**
     * Extracts printed numbers from the captured output.
     * Looks for patterns like "PROGRAM OUTPUT IS:" followed by numbers.
     */
    private String extractPrintedNumbers(String output)
    {
        // Look for the final program output
        if (output.contains("PROGRAM OUTPUT IS:")) {
            String[] lines = output.split("\n");
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].contains("PROGRAM OUTPUT IS:")) {
                    // The next line should contain the output
                    if (i + 1 < lines.length) {
                        return lines[i + 1].trim();
                    }
                }
            }
        }
        
        // If no "PROGRAM OUTPUT IS:" found, look for OUTPUT: patterns
        StringBuilder result = new StringBuilder();
        String[] lines = output.split("\n");
        for (String line : lines) {
            if (line.contains("OUTPUT:")) {
                // Extract the character after "OUTPUT:"
                String[] parts = line.split("OUTPUT:");
                if (parts.length > 1) {
                    String outputPart = parts[1].trim();
                    if (!outputPart.isEmpty()) {
                        char outputChar = outputPart.charAt(0);
                        result.append(outputChar);
                    }
                }
            }
        }
        
        return result.toString();
    }

    /**
     * Custom SecurityManager that prevents System.exit() calls by throwing an exception instead.
     * This allows us to test programs that call System.exit() without terminating the test JVM.
     */
    private static class NoExitSecurityManager extends SecurityManager 
    {
        @Override
        public void checkPermission(Permission perm) 
        {
            // Allow all permissions except exit
        }

        @Override
        public void checkPermission(Permission perm, Object context) 
        {
            // Allow all permissions except exit
        }

        @Override
        public void checkExit(int status) 
        {
            super.checkExit(status);
            throw new ExitException(status);
        }
    }

    /**
     * Exception thrown when System.exit() is called, allowing us to catch it
     * instead of terminating the JVM.
     */
    private static class ExitException extends SecurityException 
    {
        public final int status;

        public ExitException(int status) 
        {
            super("System.exit(" + status + ") called");
            this.status = status;
        }
    }

    @Nested
    @DisplayName("Stack Operation Instructions")
    class StackOperationInstructionsTest
    {
        @Test
        @DisplayName("BIPUSH should push a byte value onto the stack")
        void testBipush()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "a",
                    "b",
                    "c",
                    ".end-var",
                    "BIPUSH 1000",
                    "GOTO test",
                    "BIPUSH 1000",
                    "test:",
                    "BIPUSH 1000",
                    "IADD",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(2000, stack.get(0));
        }
        
        @Test
        @DisplayName("DUP should duplicate the top value on the stack")
        void testDup()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 42",
                    "DUP",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(2, stack.size());
            assertEquals(42, stack.get(0));
            assertEquals(42, stack.get(1));
        }
        
        @Test
        @DisplayName("SWAP should exchange the top two values on the stack")
        void testSwap()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 10",
                    "BIPUSH 20",
                    "SWAP",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(2, stack.size());
            assertEquals(20, stack.get(0));
            assertEquals(10, stack.get(1));
        }
        
        @Test
        @DisplayName("POP should remove the top value from the stack")
        void testPop()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 10",
                    "BIPUSH 20",
                    "POP",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(10, stack.get(0));
        }

        @Test
        @DisplayName("BIPUSH should push negative integer values")
        void testBipushNegative()
        {
            var stack = runMain("BIPUSH -42");
            assertEquals(1, stack.size());
            assertEquals(-42, stack.get(0));
        }

        @Test
        @DisplayName("BIPUSH should parse hexadecimal literals")
        void testBipushHex()
        {
            var stack = runMain("BIPUSH 0x2A");
            assertEquals(42, stack.get(0));
        }

        @Test
        @DisplayName("BIPUSH should parse octal literals")
        void testBipushOctal()
        {
            var stack = runMain("BIPUSH o52");
            assertEquals(42, stack.get(0));
        }

        @Test
        @DisplayName("BIPUSH 0 should push zero onto the stack")
        void testBipushZero()
        {
            var stack = runMain("BIPUSH 0");
            assertEquals(0, stack.get(0));
        }

        @Test
        @DisplayName("Chained DUP should produce three copies of top value")
        void testChainedDup()
        {
            var stack = runMain("BIPUSH 9", "DUP", "DUP");
            assertEquals(3, stack.size());
            assertEquals(9, stack.get(0));
            assertEquals(9, stack.get(1));
            assertEquals(9, stack.get(2));
        }

        @Test
        @DisplayName("Two consecutive SWAPs should restore stack order")
        void testDoubleSwap()
        {
            var stack = runMain("BIPUSH 1", "BIPUSH 2", "SWAP", "SWAP");
            assertEquals(1, stack.get(0));
            assertEquals(2, stack.get(1));
        }

        @Test
        @DisplayName("POP should preserve lower stack entries")
        void testPopPreservesLower()
        {
            var stack = runMain("BIPUSH 1", "BIPUSH 2", "BIPUSH 3", "POP");
            assertEquals(2, stack.size());
            assertEquals(1, stack.get(0));
            assertEquals(2, stack.get(1));
        }

        @Test
        @DisplayName("NOP should leave the stack unchanged")
        void testNop()
        {
            var stack = runMain("BIPUSH 7", "NOP", "NOP");
            assertEquals(1, stack.size());
            assertEquals(7, stack.get(0));
        }
    }
    
    @Nested
    @DisplayName("Arithmetic Instructions")
    class ArithmeticInstructionsTest
    {
        @Test
        @DisplayName("IADD should add the top two values on the stack")
        void testIadd()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 30",
                    "BIPUSH 12",
                    "IADD",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }
        
        @Test
        @DisplayName("ISUB should subtract the top value from the second value on the stack")
        void testIsub()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 50",
                    "BIPUSH 8",
                    "ISUB",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }
        
        @Test
        @DisplayName("IAND should perform bitwise AND on the top two values")
        void testIand()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 15",  // 1111 in binary
                    "BIPUSH 10",  // 1010 in binary
                    "IAND",       // Result: 1010 = 10
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(10, stack.get(0));
        }
        
        @Test
        @DisplayName("IOR should perform bitwise OR on the top two values")
        void testIor()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 12",  // 1100 in binary
                    "BIPUSH 5",   // 0101 in binary
                    "IOR",        // Result: 1101 = 13
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(13, stack.get(0));
        }

        @Test
        @DisplayName("IADD should add negative numbers")
        void testIaddNegatives()
        {
            assertEquals(-15, runMain("BIPUSH -10", "BIPUSH -5", "IADD").get(0));
        }

        @Test
        @DisplayName("IADD of opposite values should produce zero")
        void testIaddToZero()
        {
            assertEquals(0, runMain("BIPUSH 42", "BIPUSH -42", "IADD").get(0));
        }

        @Test
        @DisplayName("Chained IADD should sum multiple values")
        void testIaddChained()
        {
            assertEquals(10, runMain("BIPUSH 1", "BIPUSH 2", "IADD", "BIPUSH 3", "IADD", "BIPUSH 4", "IADD").get(0));
        }

        @Test
        @DisplayName("ISUB should produce negative result when top exceeds second")
        void testIsubNegativeResult()
        {
            assertEquals(-7, runMain("BIPUSH 5", "BIPUSH 12", "ISUB").get(0));
        }

        @Test
        @DisplayName("ISUB subtracting a negative value should add")
        void testIsubNegativeSubtrahend()
        {
            assertEquals(15, runMain("BIPUSH 10", "BIPUSH -5", "ISUB").get(0));
        }

        @Test
        @DisplayName("ISUB should compute second minus top")
        void testIsubOrder()
        {
            assertEquals(17, runMain("BIPUSH 20", "BIPUSH 3", "ISUB").get(0));
        }

        @Test
        @DisplayName("IAND with zero mask should yield zero")
        void testIandZeroMask()
        {
            assertEquals(0, runMain("BIPUSH 0xFF", "BIPUSH 0", "IAND").get(0));
        }

        @Test
        @DisplayName("IAND should mask hex bit patterns")
        void testIandHexMask()
        {
            assertEquals(0x30, runMain("BIPUSH 0xF2", "BIPUSH 0x31", "IAND").get(0));
        }

        @Test
        @DisplayName("IOR with zero should preserve operand")
        void testIorIdentity()
        {
            assertEquals(42, runMain("BIPUSH 42", "BIPUSH 0", "IOR").get(0));
        }

        @Test
        @DisplayName("IOR should combine disjoint nibbles")
        void testIorDisjointNibbles()
        {
            assertEquals(0xFF, runMain("BIPUSH 0xF0", "BIPUSH 0x0F", "IOR").get(0));
        }
    }
    
    @Nested
    @DisplayName("Local Variable Instructions")
    class LocalVariableInstructionsTest
    {
        @Test
        @DisplayName("ISTORE should store a value in a local variable")
        void testIstore()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "x",
                    ".end-var",
                    "BIPUSH 42",
                    "ISTORE x",
                    "ILOAD x",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }
        
        @Test
        @DisplayName("IINC should increment a local variable by a constant")
        void testIinc()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    "counter",
                    ".end-var",
                    "BIPUSH 40",
                    "ISTORE counter",
                    "IINC counter 2",
                    "ILOAD counter",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }

        @Test
        @DisplayName("ISTORE should overwrite an existing local variable")
        void testIstoreOverwrite()
        {
            var stack = runMain(".var", "x", ".end-var", "BIPUSH 1", "ISTORE x", "BIPUSH 99", "ISTORE x", "ILOAD x");
            assertEquals(99, stack.get(0));
        }

        @Test
        @DisplayName("ILOAD should read a local multiple times without mutating it")
        void testIloadMultipleTimes()
        {
            var stack = runMain(".var", "x", ".end-var", "BIPUSH 7", "ISTORE x", "ILOAD x", "ILOAD x", "IADD");
            assertEquals(14, stack.get(0));
        }

        @Test
        @DisplayName("Multiple local variables should store independent values")
        void testMultipleLocals()
        {
            var stack = runMain(".var", "x", "y", "z", ".end-var",
                    "BIPUSH 2", "ISTORE x", "BIPUSH 5", "ISTORE y", "BIPUSH 11", "ISTORE z",
                    "ILOAD x", "ILOAD y", "IADD", "ILOAD z", "IADD");
            assertEquals(18, stack.get(0));
        }

        @Test
        @DisplayName("IINC should decrement with a negative constant")
        void testIincNegative()
        {
            var stack = runMain(".var", "x", ".end-var", "BIPUSH 10", "ISTORE x", "IINC x -3", "ILOAD x");
            assertEquals(7, stack.get(0));
        }

        @Test
        @DisplayName("IINC with zero should leave variable unchanged")
        void testIincZero()
        {
            var stack = runMain(".var", "x", ".end-var", "BIPUSH 13", "ISTORE x", "IINC x 0", "ILOAD x");
            assertEquals(13, stack.get(0));
        }

        @Test
        @DisplayName("IINC should support hexadecimal increments")
        void testIincHex()
        {
            var stack = runMain(".var", "x", ".end-var", "BIPUSH 4", "ISTORE x", "IINC x 0x10", "ILOAD x");
            assertEquals(20, stack.get(0));
        }

        @Test
        @DisplayName("IINC should support octal increments")
        void testIincOctal()
        {
            var stack = runMain(".var", "x", ".end-var", "BIPUSH 2", "ISTORE x", "IINC x o10", "ILOAD x");
            assertEquals(10, stack.get(0));
        }

        @Test
        @DisplayName("IINC should not modify the operand stack")
        void testIincPreservesStack()
        {
            var stack = runMain(".var", "x", ".end-var", "BIPUSH 5", "ISTORE x", "BIPUSH 99", "IINC x 1", "ILOAD x");
            assertEquals(2, stack.size());
            assertEquals(99, stack.get(0));
            assertEquals(6, stack.get(1));
        }
    }
    
    @Nested
    @DisplayName("Control Flow Instructions")
    class ControlFlowInstructionsTest
    {
        @Test
        @DisplayName("GOTO should jump to the specified label")
        void testGoto()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 10",
                    "GOTO skip",
                    "BIPUSH 20",
                    "IADD",
                    "skip:",
                    "BIPUSH 32",
                    "IADD",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }
        
        @Test
        @DisplayName("IFEQ should jump if the top value is zero")
        void testIfeq()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 42",
                    "BIPUSH 0",
                    "IFEQ zero_branch",
                    "BIPUSH 100",  // This should be skipped
                    "zero_branch:",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }
        
        @Test
        @DisplayName("IFLT should jump if the top value is less than zero")
        void testIflt()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 42",
                    "BIPUSH -5",
                    "IFLT negative_branch",
                    "BIPUSH 100",  // This should be skipped
                    "negative_branch:",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }
        
        @Test
        @DisplayName("IF_ICMPEQ should jump if the top two values are equal")
        void testIfIcmpeq()
        {
            String code = codeWritten(
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 42",
                    "BIPUSH 10",
                    "BIPUSH 10",
                    "IF_ICMPEQ equal_branch",
                    "BIPUSH 100",  // This should be skipped
                    "equal_branch:",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }

        @Test
        @DisplayName("IFEQ should not jump when top value is positive")
        void testIfeqNotTakenPositive()
        {
            var stack = runMain("BIPUSH 1", "IFEQ skip", "BIPUSH 77", "skip:");
            assertEquals(77, stack.get(0));
        }

        @Test
        @DisplayName("IFEQ should not jump when top value is negative")
        void testIfeqNotTakenNegative()
        {
            var stack = runMain("BIPUSH -1", "IFEQ skip", "BIPUSH 88", "skip:");
            assertEquals(88, stack.get(0));
        }

        @Test
        @DisplayName("IFLT should not jump when top value is zero")
        void testIfltNotTakenOnZero()
        {
            var stack = runMain("BIPUSH 0", "IFLT neg", "BIPUSH 55", "neg:");
            assertEquals(55, stack.get(0));
        }

        @Test
        @DisplayName("IFLT should not jump when top value is positive")
        void testIfltNotTakenOnPositive()
        {
            var stack = runMain("BIPUSH 9", "IFLT neg", "BIPUSH 66", "neg:");
            assertEquals(66, stack.get(0));
        }

        @Test
        @DisplayName("IF_ICMPEQ should not jump when values differ")
        void testIfIcmpeqNotTaken()
        {
            var stack = runMain("BIPUSH 10", "BIPUSH 20", "IF_ICMPEQ eq", "BIPUSH 33", "eq:");
            assertEquals(33, stack.get(0));
        }

        @Test
        @DisplayName("IF_ICMPEQ should jump when negative values are equal")
        void testIfIcmpeqNegativeEqual()
        {
            var stack = runMain("BIPUSH 42", "BIPUSH -7", "BIPUSH -7", "IF_ICMPEQ eq", "BIPUSH 0", "eq:");
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }

        @Test
        @DisplayName("Backward GOTO loop should accumulate iterations")
        void testBackwardGotoLoop()
        {
            var stack = runMain(".var", "n", "acc", ".end-var",
                    "BIPUSH 5", "ISTORE n", "BIPUSH 0", "ISTORE acc",
                    "loop:", "ILOAD n", "IFEQ done",
                    "ILOAD acc", "ILOAD n", "IADD", "ISTORE acc",
                    "IINC n -1", "GOTO loop",
                    "done:", "ILOAD acc");
            assertEquals(15, stack.get(0));
        }

        @Test
        @DisplayName("Nested loops should compute product 3 * 4")
        void testNestedLoops()
        {
            var stack = runMain(".var", "i", "j", "acc", ".end-var",
                    "BIPUSH 3", "ISTORE i", "BIPUSH 0", "ISTORE acc",
                    "outer:", "ILOAD i", "IFEQ end_outer",
                    "BIPUSH 4", "ISTORE j",
                    "inner:", "ILOAD j", "IFEQ end_inner",
                    "IINC acc 1", "IINC j -1", "GOTO inner",
                    "end_inner:", "IINC i -1", "GOTO outer",
                    "end_outer:", "ILOAD acc");
            assertEquals(12, stack.get(0));
        }

        @Test
        @DisplayName("Forward and backward jumps should both resolve accurately")
        void testForwardAndBackwardJumps()
        {
            var stack = runMain("GOTO init", "finish:", "BIPUSH 2", "IADD", "GOTO exit",
                    "init:", "BIPUSH 40", "GOTO finish", "exit:");
            assertEquals(42, stack.get(0));
        }

        @Test
        @DisplayName("Hyphenated label names should work in jumps")
        void testHyphenatedLabels()
        {
            var stack = runMain("BIPUSH 0", "IFEQ end-if", "BIPUSH 1", "end-if:", "BIPUSH 9");
            assertEquals(9, stack.get(0));
        }
    }
    
    @Nested
    @DisplayName("Method Invocation")
    class MethodInvocationTest
    {
        @Test
        @DisplayName("INVOKEVIRTUAL should call a method and return a value")
        void testInvokeVirtual()
        {
            String code = codeWritten(
                    ".constant",
                    "SQUARE 1",
                    "OBJREF 0x0",
                    ".end-constant",
                    
                    ".main",
                    ".var",
                    ".end-var",
                    "BIPUSH 6",
                    "LDC_W OBJREF",
                    "SWAP",
                    "INVOKEVIRTUAL square",
                    ".end-main",
                    
                    ".method square(n)",
                    ".var",
                    ".end-var",
                    "ILOAD n",
                    "ILOAD n",
                    "IADD",
                    "IRETURN",
                    ".end-method"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(12, stack.get(0));
        }

        @Test
        @DisplayName("Zero-parameter method should return its computed value")
        void testZeroArgMethod()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", "LDC_W OBJREF", "INVOKEVIRTUAL get42", ".end-main",
                    ".method get42()", "BIPUSH 42", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(42, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Multi-argument method should bind arguments in push order")
        void testMultiArgOrder()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", "LDC_W OBJREF", "BIPUSH 30", "BIPUSH 7", "INVOKEVIRTUAL diff", ".end-main",
                    ".method diff(a, b)", "ILOAD a", "ILOAD b", "ISUB", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(23, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Three-argument method should bind all three parameters")
        void testThreeArgMethod()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", "LDC_W OBJREF", "BIPUSH 10", "BIPUSH 20", "BIPUSH 5", "INVOKEVIRTUAL lin", ".end-main",
                    ".method lin(a, b, c)", "ILOAD a", "ILOAD b", "IADD", "ILOAD c", "ISUB", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(25, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Callee local variables should be isolated from caller variables of the same name")
        void testLocalVariableIsolation()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", ".var", "x", ".end-var",
                    "BIPUSH 10", "ISTORE x", "LDC_W OBJREF", "INVOKEVIRTUAL clobber", "POP", "ILOAD x", ".end-main",
                    ".method clobber()", ".var", "x", ".end-var",
                    "BIPUSH 99", "ISTORE x", "ILOAD x", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(10, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Mutating a parameter via IINC should not affect the caller variable")
        void testParameterMutationIsolated()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", ".var", "v", ".end-var",
                    "BIPUSH 5", "ISTORE v", "LDC_W OBJREF", "ILOAD v", "INVOKEVIRTUAL bump", "ILOAD v", "IADD", ".end-main",
                    ".method bump(p)", "IINC p 10", "ILOAD p", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(20, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Nested method calls should restore each caller frame")
        void testNestedMethodCalls()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", "LDC_W OBJREF", "BIPUSH 5", "INVOKEVIRTUAL f", ".end-main",
                    ".method f(x)", "LDC_W OBJREF", "ILOAD x", "INVOKEVIRTUAL g", "BIPUSH 1", "IADD", "IRETURN", ".end-method",
                    ".method g(y)", "ILOAD y", "ILOAD y", "IADD", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(11, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Sequential calls to different methods should combine results")
        void testSequentialMethodCalls()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main",
                    "LDC_W OBJREF", "BIPUSH 3", "INVOKEVIRTUAL dbl",
                    "LDC_W OBJREF", "BIPUSH 4", "INVOKEVIRTUAL inc",
                    "IADD", ".end-main",
                    ".method dbl(a)", "ILOAD a", "DUP", "IADD", "IRETURN", ".end-method",
                    ".method inc(a)", "ILOAD a", "BIPUSH 1", "IADD", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(11, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Recursive method calls should maintain isolated frames")
        void testRecursiveSum()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", "LDC_W OBJREF", "BIPUSH 5", "INVOKEVIRTUAL sum", ".end-main",
                    ".method sum(n)",
                    "ILOAD n", "IFEQ base",
                    "ILOAD n", "LDC_W OBJREF", "ILOAD n", "BIPUSH 1", "ISUB", "INVOKEVIRTUAL sum", "IADD", "IRETURN",
                    "base:", "BIPUSH 0", "IRETURN",
                    ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(15, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Early IRETURN should skip trailing instructions in the method")
        void testEarlyIReturn()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", "LDC_W OBJREF", "INVOKEVIRTUAL early", ".end-main",
                    ".method early()", "BIPUSH 7", "IRETURN", "BIPUSH 99", "IRETURN", ".end-method"
            );
            program.init(code);
            program.execute();
            assertEquals(7, getStackFromMain(program).get(0));
        }
    }
    
    @Nested
    @DisplayName("Constant Pool")
    class ConstantPoolTest
    {
        @Test
        @DisplayName("LDC_W should load a constant from the constant pool")
        void testLdcW()
        {
            String code = codeWritten(
                    ".constant",
                    "ANSWER 42",
                    ".end-constant",
                    
                    ".main",
                    ".var",
                    ".end-var",
                    "LDC_W ANSWER",
                    ".end-main"
            );

            program.init(code);
            program.execute();

            var stack = getStackFromMain(program);
            assertEquals(1, stack.size());
            assertEquals(42, stack.get(0));
        }

        @Test
        @DisplayName("LDC_W should resolve constant names case-insensitively")
        void testLdcWCaseInsensitive()
        {
            String code = codeWritten(
                    ".constant", "endline 0x3b", ".end-constant",
                    ".main", "LDC_W ENDLINE", ".end-main"
            );
            program.init(code);
            program.execute();
            assertEquals(0x3b, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Constant pool should support hex, octal, and negative constants")
        void testConstantPoolNumberFormats()
        {
            String code = codeWritten(
                    ".constant", "H 0x10", "O o10", "N -4", ".end-constant",
                    ".main", "LDC_W H", "LDC_W O", "IADD", "LDC_W N", "IADD", ".end-main"
            );
            program.init(code);
            program.execute();
            assertEquals(20, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("Multiple LDC_W loads should push values in order")
        void testMultipleConstantLoads()
        {
            String code = codeWritten(
                    ".constant", "A 100", "B 30", ".end-constant",
                    ".main", "LDC_W A", "LDC_W B", "ISUB", ".end-main"
            );
            program.init(code);
            program.execute();
            assertEquals(70, getStackFromMain(program).get(0));
        }

        @Test
        @DisplayName("IN and OUT should read and emit single characters")
        void testInAndOut()
        {
            InputStream originalIn = System.in;
            PrintStream originalOut = System.out;
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            try {
                System.setIn(new ByteArrayInputStream("Z\n".getBytes()));
                System.setOut(new PrintStream(captured));

                IJVMProgram<IJVMInstruction> ioProg = new IJVMProgram<>();
                ioProg.init(codeWritten(".main", "IN", "OUT", ".end-main"));
                ioProg.execute();
            }
            finally {
                System.setIn(originalIn);
                System.setOut(originalOut);
            }
            assertEquals("Z", captured.toString());
        }

        @Test
        @DisplayName("ERR should print an error message and exit with status 1")
        void testErrExitCode()
        {
            SecurityManager originalSm = System.getSecurityManager();
            PrintStream originalOut = System.out;
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            System.setSecurityManager(new NoExitSecurityManager());
            try {
                System.setOut(new PrintStream(captured));
                program.init(codeWritten(".main", "ERR", ".end-main"));
                ExitException exit = org.junit.jupiter.api.Assertions.assertThrows(ExitException.class, program::execute);
                assertEquals(1, exit.status);
                assertTrue(captured.toString().contains("ERR"));
            }
            finally {
                System.setOut(originalOut);
                System.setSecurityManager(originalSm);
            }
        }

        @Test
        @DisplayName("HALT should print output summary and exit with status 0")
        void testHaltExitCode()
        {
            SecurityManager originalSm = System.getSecurityManager();
            PrintStream originalOut = System.out;
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            System.setSecurityManager(new NoExitSecurityManager());
            try {
                System.setOut(new PrintStream(captured));
                program.init(codeWritten(".main", "BIPUSH 65", "OUT", "HALT", ".end-main"));
                ExitException exit = org.junit.jupiter.api.Assertions.assertThrows(ExitException.class, program::execute);
                assertEquals(0, exit.status);
                assertTrue(captured.toString().contains("PROGRAM OUTPUT IS:"));
            }
            finally {
                System.setOut(originalOut);
                System.setSecurityManager(originalSm);
            }
        }

        @Test
        @DisplayName("Method area byte addresses should account for instruction sizes and 4-byte headers")
        void testMethodAreaAddresses()
        {
            String code = codeWritten(
                    ".constant", "OBJREF 0", ".end-constant",
                    ".main", "BIPUSH 1", "LDC_W OBJREF", "HALT", ".end-main",
                    ".method f()", "BIPUSH 2", "IRETURN", ".end-method"
            );
            program.init(code);

            // main: BIPUSH (2) at 0, LDC_W (3) at 2, HALT (1) at 5 -> next byte 6.
            // method f header (4 bytes): first instruction of f starts at 10.
            var mainInstrs = program.getScopes().get(0).getInstructions();
            var fInstrs = program.getScopes().get(1).getInstructions();
            assertEquals(0, mainInstrs.get(0).getAddress());
            assertEquals(2, mainInstrs.get(1).getAddress());
            assertEquals(5, mainInstrs.get(2).getAddress());
            assertEquals(10, fInstrs.get(0).getAddress());
            assertEquals(12, fInstrs.get(1).getAddress());
        }
    }

    @Test
    @DisplayName("Should iterate until zero")
    void testIter()
    {
        String code = codeWritten(
                ".main",
                ".var",
                "a",
                "b",
                "c",
                ".end-var",
                "BIPUSH 1000",
                "ISTORE a",
                "ILOAD a",
                "lab:",
                "    bipush 50",
                "    isub",
                "    dup",
                "    ifeq end",
                "    GOTO lab",
                "end:",
                "   ILOAD a",
                "   ISUB",
                ".end-main"
        );

        program.init(code);
        program.execute();

        var stack = getStackFromMain(program);
        assertEquals(-1000, stack.get(0));
    }
    
    @Test
    @DisplayName("Complex program with multiple instructions")
    void testComplexProgram()
    {
        String code = codeWritten(
                ".main",
                ".var",
                "sum",
                "i",
                ".end-var",
                "BIPUSH 0",
                "ISTORE sum",
                "BIPUSH 1",
                "ISTORE i",
                "loop:",
                "    ILOAD i",
                "    BIPUSH 5",
                "    IF_ICMPEQ end_loop",
                "    ILOAD sum",
                "    ILOAD i",
                "    IADD",
                "    ISTORE sum",
                "    ILOAD i",
                "    BIPUSH 1",
                "    IADD",
                "    ISTORE i",
                "    GOTO loop",
                "end_loop:",
                "    ILOAD sum",
                ".end-main"
        );

        program.init(code);
        program.execute();

        var stack = getStackFromMain(program);
        assertEquals(1, stack.size());
        assertEquals(10, stack.get(0));  // Sum of 1+2+3+4 = 10
    }

    private Stack<Integer> runMain(String... bodyLines)
    {
        String[] full = new String[bodyLines.length + 2];
        full[0] = ".main";
        System.arraycopy(bodyLines, 0, full, 1, bodyLines.length);
        full[full.length - 1] = ".end-main";
        program.init(codeWritten(full));
        program.execute();
        return getStackFromMain(program);
    }

    private Stack<Integer> getStackFromMain(IJVMProgram<?> program)
    {
        return program.getScopes().get(0).getStack();
    }
}