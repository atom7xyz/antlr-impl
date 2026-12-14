package xyz.atom7.parser.asm8088.semantic;

import lombok.Getter;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.jetbrains.annotations.Nullable;
import xyz.atom7.api.parser.semantic.SemanticError;
import xyz.atom7.api.parser.semantic.SemanticWarning;
import xyz.atom7.parser.asm8088Parser;
import xyz.atom7.parser.asm8088ParserBaseVisitor;
import xyz.atom7.parser.asm8088.semantic.ASM8088SymbolTable.Section;
import xyz.atom7.parser.asm8088.semantic.ASM8088SymbolTable.SymbolEntry;
import xyz.atom7.parser.asm8088.semantic.ASM8088SymbolTable.SymbolType;

import java.util.*;

/**
 * Multi-pass semantic analyzer for the Intel 8088 assembly subset.
 *
 * <p>Pass 1 collects all constant assignments and label declarations across sections,
 * rejecting duplicate definitions. Pass 2 validates every instruction's operand count,
 * operand kinds, register widths, segment-register constraints, memory addressing modes,
 * symbol references, directives, numeric ranges, section placement, and basic reachability.
 * Pass 3 reports unreferenced labels with their declaration positions.</p>
 */
public class ASM8088SemanticAnalyzer extends asm8088ParserBaseVisitor<Void>
{
    private static final int MEMORY_SIZE = 0x100000; // 1 MB 8088 address space
    private static final int BYTE_MIN = -128;
    private static final int BYTE_MAX_UNSIGNED = 0xFF;
    private static final int WORD_MIN = -32768;
    private static final int WORD_MAX_UNSIGNED = 0xFFFF;

    private static final Set<String> REGISTERS_16 = Set.of("AX", "BX", "CX", "DX", "SI", "DI", "BP", "SP");
    private static final Set<String> REGISTERS_8 = Set.of("AL", "AH", "BL", "BH", "CL", "CH", "DL", "DH");
    private static final Set<String> SEGMENT_REGISTERS = Set.of("CS", "DS", "ES", "SS");

    private static final Set<String> BASE_REGISTERS = Set.of("BX", "BP");
    private static final Set<String> INDEX_REGISTERS = Set.of("SI", "DI");
    private static final Set<String> MEMORY_REGISTERS = Set.of("BX", "BP", "SI", "DI");

    private static final Set<String> UNCONDITIONAL_TERMINATORS = Set.of("JMP", "RET", "HLT");

    private enum InstructionKind
    {
        ZERO_OP,
        JUMP_OR_CALL,
        PUSH,
        POP,
        UNARY_MOD,
        UNARY_MOD_BYTE,
        MUL_DIV,
        MUL_DIV_BYTE,
        MOV,
        ALU_TWO_OP,
        BYTE_TWO_OP
    }

    private static final class InstructionSpec
    {
        final int operandCount;
        final InstructionKind kind;

        InstructionSpec(int operandCount, InstructionKind kind)
        {
            this.operandCount = operandCount;
            this.kind = kind;
        }
    }

    private enum OperandKind
    {
        REG8,
        REG16,
        SEG_REG,
        MEMORY,
        IMMEDIATE,
        EXPR
    }

    private static final class OperandInfo
    {
        final OperandKind kind;
        final Token startToken;
        @Nullable
        final String registerName;
        @Nullable
        final String singleIdName;
        @Nullable
        final Integer constantValue;

        OperandInfo(OperandKind kind,
                    Token startToken,
                    @Nullable String registerName,
                    @Nullable String singleIdName,
                    @Nullable Integer constantValue)
        {
            this.kind = kind;
            this.startToken = startToken;
            this.registerName = registerName;
            this.singleIdName = singleIdName;
            this.constantValue = constantValue;
        }

        boolean isWritableGeneralLocation()
        {
            return kind == OperandKind.REG8 || kind == OperandKind.REG16 || kind == OperandKind.MEMORY;
        }
    }

    private static final Map<String, InstructionSpec> INSTRUCTIONS = buildInstructionTable();

    private static Map<String, InstructionSpec> buildInstructionTable()
    {
        Map<String, InstructionSpec> map = new HashMap<>();

        // Zero-operand instructions
        for (String op : List.of("RET", "HLT", "NOP", "SYS")) {
            map.put(op, new InstructionSpec(0, InstructionKind.ZERO_OP));
        }

        // Jump, call, and loop instructions (single code-label operand)
        for (String op : List.of(
                "JMP", "CALL", "LOOP", "JCXZ",
                "JE", "JZ", "JNE", "JNZ",
                "JL", "JNGE", "JLE", "JNG", "JG", "JNLE", "JGE", "JNL",
                "JB", "JNAE", "JBE", "JNA", "JA", "JNBE", "JAE", "JNB",
                "JS", "JNS", "JO", "JNO", "JP", "JPE", "JNP", "JPO", "JC", "JNC")) {
            map.put(op, new InstructionSpec(1, InstructionKind.JUMP_OR_CALL));
        }

        // Stack instructions
        map.put("PUSH", new InstructionSpec(1, InstructionKind.PUSH));
        map.put("POP", new InstructionSpec(1, InstructionKind.POP));

        // Unary modifying instructions
        for (String op : List.of("INC", "DEC", "NOT")) {
            map.put(op, new InstructionSpec(1, InstructionKind.UNARY_MOD));
        }
        for (String op : List.of("INCB", "DECB", "NOTB")) {
            map.put(op, new InstructionSpec(1, InstructionKind.UNARY_MOD_BYTE));
        }

        // Multiply / divide instructions
        for (String op : List.of("MUL", "DIV")) {
            map.put(op, new InstructionSpec(1, InstructionKind.MUL_DIV));
        }
        for (String op : List.of("MULB", "DIVB")) {
            map.put(op, new InstructionSpec(1, InstructionKind.MUL_DIV_BYTE));
        }

        // Data transfer
        map.put("MOV", new InstructionSpec(2, InstructionKind.MOV));

        // Two-operand ALU / logic instructions
        for (String op : List.of("ADD", "ADC", "SUB", "SBB", "CMP", "AND", "OR", "XOR")) {
            map.put(op, new InstructionSpec(2, InstructionKind.ALU_TWO_OP));
        }

        // Explicit 8-bit two-operand instructions
        for (String op : List.of("MOVB", "ADDB", "ADCB", "SUBB", "SBBB", "CMPB", "ANDB", "ORB", "XORB")) {
            map.put(op, new InstructionSpec(2, InstructionKind.BYTE_TWO_OP));
        }

        return Collections.unmodifiableMap(map);
    }

    @Getter
    private final ASM8088SymbolTable symbolTable;

    @Getter
    private final List<SemanticError> errors;

    @Getter
    private final List<SemanticWarning> warnings;

    public ASM8088SemanticAnalyzer()
    {
        this.symbolTable = new ASM8088SymbolTable();
        this.errors = new ArrayList<>();
        this.warnings = new ArrayList<>();
    }

    /**
     * Runs semantic analysis on an 8088 parse tree.
     *
     * @param tree The root parse tree ({@link asm8088Parser.ProgramContext})
     */
    public void analyze(@Nullable ParseTree tree)
    {
        errors.clear();
        warnings.clear();
        symbolTable.clear();

        if (tree instanceof asm8088Parser.ProgramContext) {
            analyzeProgram((asm8088Parser.ProgramContext) tree);
        }
        else if (tree != null) {
            visit(tree);
        }
    }

    public boolean hasErrors()
    {
        return !errors.isEmpty();
    }

    public boolean hasWarnings()
    {
        return !warnings.isEmpty();
    }

    @Override
    public Void visitProgram(asm8088Parser.ProgramContext ctx)
    {
        analyzeProgram(ctx);
        return null;
    }

    private void analyzeProgram(asm8088Parser.ProgramContext ctx)
    {
        List<asm8088Parser.LineContext> lines = ctx.line();
        if (lines == null) {
            return;
        }

        collectDeclarations(lines);
        validateLines(lines);
        reportUnreferencedLabels();
    }

    // -------------------------------------------------------------------------
    // Pass 1: Collect constants and labels across all sections
    // -------------------------------------------------------------------------

    private void collectDeclarations(List<asm8088Parser.LineContext> lines)
    {
        Section currentSection = null;

        for (asm8088Parser.LineContext line : lines)
        {
            if (line.section() != null) {
                currentSection = extractSection(line.section());
            }

            if (line.assignment() != null) {
                collectAssignment(line.assignment());
            }

            if (line.labelDecl() != null) {
                boolean hasDirective = line.statement() != null && line.statement().directive() != null;
                boolean hasInstruction = line.statement() != null && line.statement().instruction() != null;
                collectLabel(line.labelDecl(), currentSection, hasDirective, hasInstruction);
            }
        }
    }

    private void collectAssignment(asm8088Parser.AssignmentContext ctx)
    {
        if (ctx.ID() == null) {
            return;
        }

        String name = ctx.ID().getText();
        Token idToken = ctx.ID().getSymbol();

        SymbolEntry existing = symbolTable.lookup(name);
        if (existing != null) {
            addError("Constant '" + name + "' is already defined (first defined at line " + existing.getLine() + ")",
                    idToken);
            return;
        }

        TerminalNode valueNode = getAssignmentValueNode(ctx);
        if (valueNode == null) {
            return;
        }

        Integer parsed = parseInteger(valueNode.getText());
        if (parsed == null) {
            addError("Invalid integer value '" + valueNode.getText() + "' for constant '" + name + "'",
                    valueNode.getSymbol());
            return;
        }

        symbolTable.defineConstant(name, parsed, idToken);
    }

    @Nullable
    private TerminalNode getAssignmentValueNode(asm8088Parser.AssignmentContext ctx)
    {
        if (ctx.HEX() != null) {
            return ctx.HEX();
        }
        if (ctx.OCT() != null) {
            return ctx.OCT();
        }
        return ctx.NUM();
    }

    private void collectLabel(asm8088Parser.LabelDeclContext ctx,
                              @Nullable Section currentSection,
                              boolean hasDirective,
                              boolean hasInstruction)
    {
        if (ctx.ID() == null) {
            return;
        }

        String label = ctx.ID().getText();
        Token idToken = ctx.ID().getSymbol();

        SymbolEntry existing = symbolTable.lookup(label);
        if (existing != null) {
            addError("Label '" + label + "' is already defined (first defined at line " + existing.getLine() + ")",
                    idToken);
            return;
        }

        symbolTable.defineLabel(label, currentSection, hasDirective, idToken);

        if ((currentSection == Section.DATA || currentSection == Section.BSS) && !hasDirective && !hasInstruction) {
            addWarning("Label '" + label + "' in " + currentSection + " section has no data directive on the same line",
                    idToken);
        }
    }

    // -------------------------------------------------------------------------
    // Pass 2: Validate instructions, operands, directives, sections, and flow
    // -------------------------------------------------------------------------

    private void validateLines(List<asm8088Parser.LineContext> lines)
    {
        Section currentSection = null;
        boolean reachableInText = true;
        boolean reportedUnreachableBlock = false;

        for (asm8088Parser.LineContext line : lines)
        {
            if (line.section() != null) {
                currentSection = extractSection(line.section());
                continue;
            }

            if (line.labelDecl() != null) {
                if (currentSection == null) {
                    addWarning("Label '" + line.labelDecl().ID().getText() + "' declared outside any section",
                            line.labelDecl().ID().getSymbol());
                }
                else if (currentSection == Section.TEXT) {
                    reachableInText = true;
                    reportedUnreachableBlock = false;
                }
            }

            asm8088Parser.StatementContext stmt = line.statement();
            if (stmt == null) {
                continue;
            }

            if (stmt.directive() != null) {
                validateDirective(stmt.directive(), currentSection, line.labelDecl() != null);
            }
            else if (stmt.instruction() != null) {
                if (currentSection == Section.TEXT && !reachableInText && !reportedUnreachableBlock) {
                    addWarning("Unreachable instruction '" + stmt.instruction().mnemonic().getText().toUpperCase(Locale.ROOT) + "'",
                            stmt.instruction().getStart());
                    reportedUnreachableBlock = true;
                }

                String mnemonic = validateInstruction(stmt.instruction(), currentSection);

                if (currentSection == Section.TEXT && mnemonic != null && UNCONDITIONAL_TERMINATORS.contains(mnemonic)) {
                    reachableInText = false;
                }
            }
        }
    }

    private void validateDirective(asm8088Parser.DirectiveContext ctx,
                                   @Nullable Section currentSection,
                                   boolean hasLabel)
    {
        if (ctx.BYTE() != null) {
            Token token = ctx.BYTE().getSymbol();
            if (currentSection == null) {
                addWarning("Directive used without a section defined", token);
            }
            else if (currentSection != Section.DATA) {
                addWarning(".BYTE directive should be in .DATA section", token);
            }
            else if (!hasLabel) {
                addWarning(".BYTE directive has no label on the same line and will not be initialized", token);
            }

            validateByteValues(ctx.valueList());
        }
        else if (ctx.ASCII() != null) {
            Token token = ctx.ASCII().getSymbol();
            if (currentSection == null) {
                addWarning("Directive used without a section defined", token);
            }
            else if (currentSection != Section.DATA) {
                addWarning(".ASCII directive should be in .DATA section", token);
            }
            else if (!hasLabel) {
                addWarning(".ASCII directive has no label on the same line", token);
            }
        }
        else if (ctx.SPACE() != null) {
            Token token = ctx.SPACE().getSymbol();
            if (currentSection == null) {
                addWarning("Directive used without a section defined", token);
            }
            else if (currentSection != Section.DATA && currentSection != Section.BSS) {
                addWarning(".SPACE directive should be in .DATA or .BSS section", token);
            }
            else if (!hasLabel) {
                addWarning(".SPACE directive has no label on the same line", token);
            }

            validateSpaceSize(ctx.NUM());
        }
    }

    private void validateByteValues(@Nullable asm8088Parser.ValueListContext valueList)
    {
        if (valueList == null) {
            return;
        }

        for (int i = 0; i < valueList.getChildCount(); i++)
        {
            ParseTree child = valueList.getChild(i);
            if (!(child instanceof TerminalNode)) {
                continue;
            }

            TerminalNode node = (TerminalNode) child;
            int type = node.getSymbol().getType();
            if (type != asm8088Parser.HEX && type != asm8088Parser.NUM && type != asm8088Parser.OCT) {
                continue;
            }

            Integer value = parseInteger(node.getText());
            if (value == null) {
                addError("Invalid integer value '" + node.getText() + "' in .BYTE directive", node.getSymbol());
            }
            else if (value < BYTE_MIN || value > BYTE_MAX_UNSIGNED) {
                addWarning("Value " + value + " in .BYTE directive exceeds 8-bit range (-128..255) and will be truncated",
                        node.getSymbol());
            }
        }
    }

    private void validateSpaceSize(@Nullable TerminalNode numNode)
    {
        if (numNode == null) {
            return;
        }

        Integer size = parseInteger(numNode.getText());
        if (size == null) {
            addError("Invalid size '" + numNode.getText() + "' in .SPACE directive", numNode.getSymbol());
            return;
        }

        if (size < 0) {
            addError(".SPACE size cannot be negative: " + size, numNode.getSymbol());
        }
        else if (size == 0) {
            addWarning(".SPACE directive reserves 0 bytes", numNode.getSymbol());
        }
        else if (size > MEMORY_SIZE) {
            addError(".SPACE size " + size + " exceeds 8088 memory size (" + MEMORY_SIZE + " bytes)",
                    numNode.getSymbol());
        }
    }

    @Nullable
    private String validateInstruction(asm8088Parser.InstructionContext ctx, @Nullable Section currentSection)
    {
        if (ctx.mnemonic() == null) {
            return null;
        }

        String mnemonic = ctx.mnemonic().getText().toUpperCase(Locale.ROOT);
        Token mnemonicToken = ctx.mnemonic().getStart();
        InstructionSpec spec = INSTRUCTIONS.get(mnemonic);

        if (spec == null) {
            addError("Unknown instruction '" + mnemonic + "'", mnemonicToken);
            return null;
        }

        // Section placement warnings
        if (currentSection == null) {
            addWarning("Instruction '" + mnemonic + "' used outside any section (missing .SECT .TEXT)", mnemonicToken);
        }
        else if (currentSection != Section.TEXT) {
            if (spec.kind == InstructionKind.JUMP_OR_CALL) {
                addWarning("Jump/call instruction used outside .TEXT section", mnemonicToken);
            }
            else {
                addWarning("Instruction '" + mnemonic + "' used outside .TEXT section", mnemonicToken);
            }
        }

        List<asm8088Parser.OperandContext> operands = ctx.operandList() != null
                ? ctx.operandList().operand()
                : Collections.emptyList();

        if (operands.size() != spec.operandCount) {
            String expectedWord = spec.operandCount == 1 ? "operand" : "operands";
            addError("Instruction '" + mnemonic + "' expects " + spec.operandCount + " " + expectedWord
                    + ", found " + operands.size(), mnemonicToken);
            return mnemonic;
        }

        switch (spec.kind) {
            case ZERO_OP:
                return mnemonic;

            case JUMP_OR_CALL:
                validateJumpOrCall(mnemonic, operands.get(0));
                return mnemonic;

            case PUSH:
                validatePush(operands.get(0));
                return mnemonic;

            case POP:
                validatePop(operands.get(0));
                return mnemonic;

            case UNARY_MOD:
                validateUnaryModifying(mnemonic, operands.get(0));
                return mnemonic;

            case UNARY_MOD_BYTE:
                validateUnaryModifyingByte(mnemonic, operands.get(0));
                return mnemonic;

            case MUL_DIV:
                validateMulDiv(mnemonic, operands.get(0), false);
                return mnemonic;

            case MUL_DIV_BYTE:
                validateMulDiv(mnemonic, operands.get(0), true);
                return mnemonic;

            case MOV:
                validateMov(operands.get(0), operands.get(1));
                return mnemonic;

            case ALU_TWO_OP:
                validateAluTwoOp(mnemonic, operands.get(0), operands.get(1));
                return mnemonic;

            case BYTE_TWO_OP:
                validateByteTwoOp(mnemonic, operands.get(0), operands.get(1));
                return mnemonic;
        }

        return mnemonic;
    }

    // -------------------------------------------------------------------------
    // Instruction-family validation
    // -------------------------------------------------------------------------

    private void validateJumpOrCall(String mnemonic, asm8088Parser.OperandContext targetCtx)
    {
        if (targetCtx.expr() == null) {
            addError("Instruction '" + mnemonic + "' requires a code label operand", targetCtx.getStart());
            return;
        }

        asm8088Parser.ExprContext exprCtx = targetCtx.expr();
        if (!isSingleIdentifierExpr(exprCtx)) {
            addError("Target of '" + mnemonic + "' must be a single code label", exprCtx.getStart());
            return;
        }

        TerminalNode idNode = exprCtx.ID(0);
        String target = idNode.getText();
        Token token = idNode.getSymbol();

        SymbolEntry entry = symbolTable.lookup(target);
        if (entry == null) {
            addError(formatUndefinedSymbol("Label", target), token);
            return;
        }

        if (entry.getType() == SymbolType.CONSTANT) {
            addError("Cannot jump/call to constant '" + target + "'; expected a code label", token);
            return;
        }

        if (entry.getType() == SymbolType.DATA_LABEL) {
            addError("Cannot jump/call to data label '" + target + "'; expected a code label in .TEXT", token);
            return;
        }

        symbolTable.markReferenced(target);
    }

    private void validatePush(asm8088Parser.OperandContext srcCtx)
    {
        OperandInfo src = analyzeOperand(srcCtx);

        if (src.kind == OperandKind.REG8) {
            addError("Instruction 'PUSH' requires a 16-bit operand, cannot push 8-bit register '"
                    + src.registerName + "'", src.startToken);
            return;
        }

        checkImmediateRange(src, false);
    }

    private void validatePop(asm8088Parser.OperandContext destCtx)
    {
        OperandInfo dest = analyzeOperand(destCtx);

        if (dest.kind == OperandKind.REG8) {
            addError("Instruction 'POP' requires a 16-bit destination, cannot pop into 8-bit register '"
                    + dest.registerName + "'", dest.startToken);
            return;
        }

        if (dest.kind == OperandKind.SEG_REG && "CS".equals(dest.registerName)) {
            addError("CS cannot be the destination of POP", dest.startToken);
            return;
        }

        if (dest.kind != OperandKind.REG16 && dest.kind != OperandKind.SEG_REG && dest.kind != OperandKind.MEMORY) {
            addError("Destination of 'POP' must be a 16-bit register or memory operand", dest.startToken);
        }
    }

    private void validateUnaryModifying(String mnemonic, asm8088Parser.OperandContext destCtx)
    {
        OperandInfo dest = analyzeOperand(destCtx);

        if (dest.kind == OperandKind.SEG_REG) {
            addError("Segment register '" + dest.registerName + "' cannot be used with '" + mnemonic + "'",
                    dest.startToken);
            return;
        }

        if (!dest.isWritableGeneralLocation()) {
            addError("Destination of '" + mnemonic + "' must be a register or memory operand", dest.startToken);
        }
    }

    private void validateUnaryModifyingByte(String mnemonic, asm8088Parser.OperandContext destCtx)
    {
        OperandInfo dest = analyzeOperand(destCtx);

        if (dest.kind == OperandKind.REG16 || dest.kind == OperandKind.SEG_REG) {
            addError("Byte instruction requires byte register for '" + mnemonic + "', found '"
                    + dest.registerName + "'", dest.startToken);
            return;
        }

        if (dest.kind != OperandKind.REG8 && dest.kind != OperandKind.MEMORY) {
            addError("Destination of '" + mnemonic + "' must be an 8-bit register or memory operand", dest.startToken);
        }
    }

    private void validateMulDiv(String mnemonic, asm8088Parser.OperandContext srcCtx, boolean byteOp)
    {
        OperandInfo src = analyzeOperand(srcCtx);

        if (byteOp) {
            if (src.kind == OperandKind.REG16 || src.kind == OperandKind.SEG_REG) {
                addError("Byte instruction requires byte register for '" + mnemonic + "', found '"
                        + src.registerName + "'", src.startToken);
                return;
            }
        }
        else if (src.kind == OperandKind.SEG_REG) {
            addError("Segment register '" + src.registerName + "' cannot be used with '" + mnemonic + "'",
                    src.startToken);
            return;
        }

        if (src.constantValue != null) {
            if ("DIV".equals(mnemonic) && src.constantValue == 0) {
                addWarning("Division by zero", src.startToken);
            }
            else if ("DIVB".equals(mnemonic) && (src.constantValue & 0xFF) == 0) {
                addWarning("Division by zero", src.startToken);
            }
        }

        checkImmediateRange(src, byteOp);
    }

    private void validateMov(asm8088Parser.OperandContext destCtx, asm8088Parser.OperandContext srcCtx)
    {
        OperandInfo dest = analyzeOperand(destCtx);
        OperandInfo src = analyzeOperand(srcCtx);

        if (dest.kind == OperandKind.IMMEDIATE || dest.kind == OperandKind.EXPR) {
            addError("Destination of 'MOV' must be a register or memory operand", dest.startToken);
            return;
        }

        if (dest.kind == OperandKind.SEG_REG && "CS".equals(dest.registerName)) {
            addError("CS cannot be the destination of MOV", dest.startToken);
            return;
        }

        if (dest.kind == OperandKind.MEMORY && src.kind == OperandKind.MEMORY) {
            addError("Cannot perform memory-to-memory operation in 'MOV'", src.startToken);
            return;
        }

        if (dest.kind == OperandKind.SEG_REG) {
            if (src.kind == OperandKind.SEG_REG) {
                addError("Cannot move directly between segment registers '" + dest.registerName
                        + "' and '" + src.registerName + "'", src.startToken);
            }
            else if (src.kind == OperandKind.IMMEDIATE || src.kind == OperandKind.EXPR) {
                addError("Cannot load an immediate value directly into segment register '" + dest.registerName + "'",
                        src.startToken);
            }
            else if (src.kind == OperandKind.REG8) {
                addError("Operand size mismatch in 'MOV': cannot move 8-bit register '" + src.registerName
                        + "' into 16-bit segment register '" + dest.registerName + "'", src.startToken);
            }
            return;
        }

        if (src.kind == OperandKind.SEG_REG) {
            if (dest.kind == OperandKind.REG8) {
                addError("Operand size mismatch in 'MOV': cannot move 16-bit segment register '" + src.registerName
                        + "' into 8-bit register '" + dest.registerName + "'", src.startToken);
            }
            return;
        }

        if (hasRegisterWidthMismatch(dest, src)) {
            addError("Operand size mismatch in 'MOV': cannot mix '" + dest.registerName
                    + "' and '" + src.registerName + "'", src.startToken);
            return;
        }

        checkImmediateRange(src, dest.kind == OperandKind.REG8);
    }

    private void validateAluTwoOp(String mnemonic,
                                  asm8088Parser.OperandContext op1Ctx,
                                  asm8088Parser.OperandContext op2Ctx)
    {
        OperandInfo op1 = analyzeOperand(op1Ctx);
        OperandInfo op2 = analyzeOperand(op2Ctx);

        if (op1.kind == OperandKind.SEG_REG) {
            addError("Segment register '" + op1.registerName + "' cannot be used with '" + mnemonic + "'",
                    op1.startToken);
            return;
        }

        if (!op1.isWritableGeneralLocation()) {
            String role = "CMP".equals(mnemonic) ? "First operand" : "Destination";
            addError(role + " of '" + mnemonic + "' must be a register or memory operand", op1.startToken);
            return;
        }

        if (op2.kind == OperandKind.SEG_REG) {
            addError("Segment register '" + op2.registerName + "' cannot be used with '" + mnemonic + "'",
                    op2.startToken);
            return;
        }

        if (op1.kind == OperandKind.MEMORY && op2.kind == OperandKind.MEMORY) {
            addError("Cannot perform memory-to-memory operation in '" + mnemonic + "'", op2.startToken);
            return;
        }

        if (hasRegisterWidthMismatch(op1, op2)) {
            addError("Operand size mismatch in '" + mnemonic + "': cannot mix '" + op1.registerName
                    + "' and '" + op2.registerName + "'", op2.startToken);
            return;
        }

        checkImmediateRange(op2, op1.kind == OperandKind.REG8);
    }

    private void validateByteTwoOp(String mnemonic,
                                   asm8088Parser.OperandContext op1Ctx,
                                   asm8088Parser.OperandContext op2Ctx)
    {
        OperandInfo op1 = analyzeOperand(op1Ctx);
        OperandInfo op2 = analyzeOperand(op2Ctx);

        boolean op1Error = false;

        if (op1.kind == OperandKind.REG16 || op1.kind == OperandKind.SEG_REG) {
            addError("Byte instruction requires byte register for '" + mnemonic + "', found '"
                    + op1.registerName + "'", op1.startToken);
            op1Error = true;
        }
        else if (op1.kind != OperandKind.REG8 && op1.kind != OperandKind.MEMORY) {
            String role = "CMPB".equals(mnemonic) ? "First operand" : "Destination";
            addError(role + " of '" + mnemonic + "' must be an 8-bit register or memory operand", op1.startToken);
            op1Error = true;
        }

        if (op2.kind == OperandKind.REG16 || op2.kind == OperandKind.SEG_REG) {
            addError("Byte instruction requires byte register for '" + mnemonic + "', found '"
                    + op2.registerName + "'", op2.startToken);
            return;
        }

        if (op1Error) {
            return;
        }

        if (op1.kind == OperandKind.MEMORY && op2.kind == OperandKind.MEMORY) {
            addError("Cannot perform memory-to-memory operation in '" + mnemonic + "'", op2.startToken);
            return;
        }

        checkImmediateRange(op2, true);
    }

    private boolean hasRegisterWidthMismatch(OperandInfo op1, OperandInfo op2)
    {
        return (op1.kind == OperandKind.REG8 && op2.kind == OperandKind.REG16)
                || (op1.kind == OperandKind.REG16 && op2.kind == OperandKind.REG8);
    }

    private void checkImmediateRange(OperandInfo operand, boolean byteWidth)
    {
        if (operand.constantValue == null) {
            return;
        }

        int value = operand.constantValue;
        if (byteWidth) {
            if (value < BYTE_MIN || value > BYTE_MAX_UNSIGNED) {
                addWarning("Immediate value " + value + " exceeds 8-bit range (-128..255) and will be truncated",
                        operand.startToken);
            }
        }
        else {
            if (value < WORD_MIN || value > WORD_MAX_UNSIGNED) {
                addWarning("Immediate value " + value + " exceeds 16-bit range (-32768..65535) and will be truncated",
                        operand.startToken);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Operand analysis (register, immediate, memory, expression)
    // -------------------------------------------------------------------------

    private OperandInfo analyzeOperand(asm8088Parser.OperandContext ctx)
    {
        if (ctx.register() != null) {
            String reg = ctx.register().getText().toUpperCase(Locale.ROOT);
            Token token = ctx.register().getStart();
            if (REGISTERS_8.contains(reg)) {
                return new OperandInfo(OperandKind.REG8, token, reg, null, null);
            }
            if (REGISTERS_16.contains(reg)) {
                return new OperandInfo(OperandKind.REG16, token, reg, null, null);
            }
            return new OperandInfo(OperandKind.SEG_REG, token, reg, null, null);
        }

        if (ctx.immediate() != null) {
            Token token = ctx.immediate().getStart();
            Integer value = parseInteger(ctx.immediate().getText());
            if (value == null) {
                addError("Invalid integer immediate '" + ctx.immediate().getText() + "'", token);
            }
            return new OperandInfo(OperandKind.IMMEDIATE, token, null, null, value);
        }

        if (ctx.memory() != null) {
            validateMemory(ctx.memory());
            return new OperandInfo(OperandKind.MEMORY, ctx.memory().getStart(), null, null, null);
        }

        return analyzeExpr(ctx.expr(), false);
    }

    private void validateMemory(asm8088Parser.MemoryContext ctx)
    {
        asm8088Parser.MemoryExpressionContext memExpr = ctx.memoryExpression();
        if (memExpr == null) {
            // Outer-displacement / double-parenthesis forms: 8(BP), (BX)(SI), v1(BX)(SI), 8[BP], [BX][SI]
            validateMemoryRegisters(ctx.register());

            if (ctx.expr() != null) {
                OperandInfo offset = analyzeExpr(ctx.expr(), true);
                if (offset.constantValue != null
                        && (offset.constantValue < WORD_MIN || offset.constantValue > WORD_MAX_UNSIGNED)) {
                    addWarning("Memory displacement " + offset.constantValue + " exceeds 16-bit range (-32768..65535)",
                            offset.startToken);
                }
            }
            return;
        }

        // Validate addressing registers (only BX, BP, SI, DI; at most one base + one index)
        List<asm8088Parser.RegisterContext> regs = memExpr.register();
        validateMemoryRegisters(regs);

        // Validate symbol reference inside brackets/parentheses
        TerminalNode idNode = memExpr.ID();
        if (idNode != null) {
            String id = idNode.getText();
            Token token = idNode.getSymbol();
            SymbolEntry entry = symbolTable.lookup(id);

            if (entry == null) {
                addError(formatUndefinedSymbol("Symbol", id), token);
            }
            else if (entry.getType() == SymbolType.CODE_LABEL) {
                addError("Cannot use code label '" + id + "' as a memory address", token);
            }
            else {
                symbolTable.markReferenced(id);
            }
        }

        // Validate direct address or displacement
        Integer displacement = null;
        Token dispToken = null;

        if (memExpr.immediate() != null) {
            dispToken = memExpr.immediate().getStart();
            displacement = parseInteger(memExpr.immediate().getText());
            if (displacement == null) {
                addError("Invalid integer offset '" + memExpr.immediate().getText() + "' in memory expression",
                        dispToken);
                return;
            }
            if (memExpr.MINUS() != null) {
                displacement = -displacement;
            }
        }
        else if (memExpr.signedNumber() != null) {
            dispToken = memExpr.signedNumber().getStart();
            displacement = parseInteger(memExpr.signedNumber().getText());
            if (displacement == null) {
                addError("Invalid integer offset '" + memExpr.signedNumber().getText() + "' in memory expression",
                        dispToken);
                return;
            }
        }

        if (displacement == null) {
            return;
        }

        if (regs.isEmpty() && idNode == null) {
            // Pure direct numeric address: [addr]
            if (displacement < 0) {
                addError("Direct memory address cannot be negative: " + displacement, dispToken);
            }
            else if (displacement >= MEMORY_SIZE) {
                addWarning("Direct memory address " + displacement + " exceeds 20-bit address space (0xFFFFF) and will wrap",
                        dispToken);
            }
        }
        else if (displacement < WORD_MIN || displacement > WORD_MAX_UNSIGNED) {
            addWarning("Memory displacement " + displacement + " exceeds 16-bit range (-32768..65535)", dispToken);
        }
    }

    private void validateMemoryRegisters(List<asm8088Parser.RegisterContext> regs)
    {
        boolean allRegistersValid = true;

        for (asm8088Parser.RegisterContext regCtx : regs)
        {
            String reg = regCtx.getText().toUpperCase(Locale.ROOT);
            if (!MEMORY_REGISTERS.contains(reg)) {
                addError("Invalid register '" + reg + "' in memory addressing (only BX, BP, SI, DI are allowed)",
                        regCtx.getStart());
                allRegistersValid = false;
            }
        }

        if (allRegistersValid && regs.size() == 2) {
            String r1 = regs.get(0).getText().toUpperCase(Locale.ROOT);
            String r2 = regs.get(1).getText().toUpperCase(Locale.ROOT);
            boolean validPair = (BASE_REGISTERS.contains(r1) && INDEX_REGISTERS.contains(r2))
                    || (INDEX_REGISTERS.contains(r1) && BASE_REGISTERS.contains(r2));

            if (!validPair) {
                addError("Invalid register combination '" + r1 + " + " + r2
                        + "' in memory addressing (must combine a base register BX/BP with an index register SI/DI)",
                        regs.get(1).getStart());
            }
        }
    }

    private OperandInfo analyzeExpr(asm8088Parser.ExprContext ctx, boolean inMemoryAddress)
    {
        String singleId = isSingleIdentifierExpr(ctx) ? ctx.ID(0).getText() : null;
        boolean allConstant = true;
        long total = 0;
        int sign = 1;

        for (int i = 0; i < ctx.getChildCount(); i++)
        {
            ParseTree child = ctx.getChild(i);

            if (child instanceof asm8088Parser.SignedNumberContext) {
                Token token = ((asm8088Parser.SignedNumberContext) child).getStart();
                Integer value = parseInteger(child.getText());
                if (value == null) {
                    addError("Invalid integer literal '" + child.getText() + "' in expression", token);
                    allConstant = false;
                }
                else {
                    total += value;
                }
                sign = 1;
                continue;
            }

            if (!(child instanceof TerminalNode)) {
                continue;
            }

            TerminalNode node = (TerminalNode) child;
            int type = node.getSymbol().getType();

            if (type == asm8088Parser.PLUS) {
                sign = 1;
                continue;
            }
            if (type == asm8088Parser.MINUS) {
                sign = -1;
                continue;
            }

            if (type == asm8088Parser.ID) {
                String id = node.getText();
                SymbolEntry entry = symbolTable.lookup(id);

                if (entry == null) {
                    addError(formatUndefinedSymbol("Symbol", id), node.getSymbol());
                    allConstant = false;
                }
                else if (entry.getType() == SymbolType.CODE_LABEL) {
                    String role = inMemoryAddress ? "as a memory address" : "as a value operand";
                    addError("Cannot use code label '" + id + "' " + role, node.getSymbol());
                    allConstant = false;
                }
                else {
                    symbolTable.markReferenced(id);
                    if (entry.getType() == SymbolType.CONSTANT && entry.getValue() != null) {
                        total += (long) sign * entry.getValue();
                    }
                    else {
                        allConstant = false;
                    }
                }
                sign = 1;
            }
            else if (type == asm8088Parser.NUM || type == asm8088Parser.HEX || type == asm8088Parser.OCT) {
                Integer value = parseInteger(node.getText());
                if (value == null) {
                    addError("Invalid integer literal '" + node.getText() + "' in expression", node.getSymbol());
                    allConstant = false;
                }
                else {
                    total += (long) sign * value;
                }
                sign = 1;
            }
        }

        Integer constVal = allConstant && total >= Integer.MIN_VALUE && total <= Integer.MAX_VALUE
                ? (int) total
                : null;

        return new OperandInfo(OperandKind.EXPR, ctx.getStart(), null, singleId, constVal);
    }

    private boolean isSingleIdentifierExpr(asm8088Parser.ExprContext ctx)
    {
        if (ctx.getChildCount() != 1) {
            return false;
        }
        ParseTree only = ctx.getChild(0);
        return only instanceof TerminalNode && ((TerminalNode) only).getSymbol().getType() == asm8088Parser.ID;
    }

    // -------------------------------------------------------------------------
    // Pass 3: Unreferenced labels
    // -------------------------------------------------------------------------

    private void reportUnreferencedLabels()
    {
        for (SymbolEntry entry : symbolTable.getUnreferencedLabels())
        {
            if ("main".equalsIgnoreCase(entry.getName())) {
                continue;
            }
            addWarning("Label '" + entry.getName() + "' is defined but never referenced",
                    entry.getDeclarationToken());
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    @Nullable
    private Section extractSection(asm8088Parser.SectionContext ctx)
    {
        if (ctx.TEXT() != null) {
            return Section.TEXT;
        }
        if (ctx.DATA() != null) {
            return Section.DATA;
        }
        if (ctx.BSS() != null) {
            return Section.BSS;
        }
        return null;
    }

    /**
     * Parses a decimal, hexadecimal ({@code 0x1B}), or octal ({@code 033}) literal
     * with an optional leading minus sign, matching {@code ASM8088Program.parseNumber}.
     */
    @Nullable
    static Integer parseInteger(String text)
    {
        if (text == null) {
            return null;
        }

        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }

        boolean negative = trimmed.startsWith("-");
        String digits = negative ? trimmed.substring(1) : trimmed;

        if (digits.isEmpty()) {
            return null;
        }

        try {
            if (digits.startsWith("0x") || digits.startsWith("0X")) {
                if (digits.length() <= 2) {
                    return null;
                }
                int value = Integer.parseInt(digits.substring(2), 16);
                return negative ? -value : value;
            }

            if (digits.matches("0[0-7]+")) {
                int value = Integer.parseInt(digits.substring(1), 8);
                return negative ? -value : value;
            }

            return Integer.parseInt(trimmed);
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

    private String formatUndefinedSymbol(String kind, String name)
    {
        SymbolEntry similar = symbolTable.lookupCaseInsensitive(name);
        if (similar != null && !similar.getName().equals(name)) {
            return kind + " '" + name + "' is not defined (did you mean '" + similar.getName()
                    + "'? Symbol names are case-sensitive)";
        }
        return kind + " '" + name + "' is not defined";
    }

    private void addError(String message, @Nullable Token token)
    {
        errors.add(new SemanticError(message, token));
    }

    private void addWarning(String message, @Nullable Token token)
    {
        warnings.add(new SemanticWarning(message, token));
    }
}
