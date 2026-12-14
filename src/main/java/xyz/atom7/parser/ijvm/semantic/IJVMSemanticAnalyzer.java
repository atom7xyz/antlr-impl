package xyz.atom7.parser.ijvm.semantic;

import lombok.Getter;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.jetbrains.annotations.Nullable;
import xyz.atom7.api.parser.semantic.SemanticError;
import xyz.atom7.api.parser.semantic.SemanticWarning;
import xyz.atom7.parser.IJVMParser;
import xyz.atom7.parser.IJVMParserBaseVisitor;
import xyz.atom7.parser.ijvm.semantic.IJVMSymbolTable.ConstantEntry;
import xyz.atom7.parser.ijvm.semantic.IJVMSymbolTable.LabelEntry;
import xyz.atom7.parser.ijvm.semantic.IJVMSymbolTable.MethodEntry;
import xyz.atom7.parser.ijvm.semantic.IJVMSymbolTable.ScopeTable;
import xyz.atom7.parser.ijvm.semantic.IJVMSymbolTable.VariableEntry;

import java.util.*;

/**
 * Multi-pass, control-flow-aware semantic analyzer for IJVM assembly programs.
 *
 * <p>Analysis proceeds in three passes:</p>
 * <ol>
 *   <li>Collect global {@code .constant} entries and {@code .method} signatures (checking
 *       duplicate names, reserved {@code main} name, duplicate parameters, and integer formats).</li>
 *   <li>Validate {@code .var} block placement/uniqueness and collect local variables and labels
 *       in {@code .main} and every {@code .method}.</li>
 *   <li>Validate every instruction's operands and symbol references, then run CFG reachability,
 *       return-path verification, definite-assignment dataflow, and minimum stack-depth dataflow,
 *       followed by unused-symbol warnings.</li>
 * </ol>
 */
public class IJVMSemanticAnalyzer extends IJVMParserBaseVisitor<Void>
{
    private static final int MAX_STACK_TRACK = 10_000;
    private static final int MAX_LOCAL_SLOTS = 255;

    private static final class BlockUnit
    {
        final String name;
        final boolean isMain;
        final ParserRuleContext blockCtx;
        @Nullable
        final IJVMParser.MethodDeclContext methodDecl;
        final List<IJVMParser.StatementContext> statements;
        final ScopeTable scopeTable;

        BlockUnit(String name,
                  boolean isMain,
                  ParserRuleContext blockCtx,
                  @Nullable IJVMParser.MethodDeclContext methodDecl,
                  List<IJVMParser.StatementContext> statements,
                  ScopeTable scopeTable)
        {
            this.name = name;
            this.isMain = isMain;
            this.blockCtx = blockCtx;
            this.methodDecl = methodDecl;
            this.statements = statements;
            this.scopeTable = scopeTable;
        }
    }

    private static final class StackEffect
    {
        final int pops;
        final int pushes;

        StackEffect(int pops, int pushes)
        {
            this.pops = pops;
            this.pushes = pushes;
        }
    }

    @Getter
    private final IJVMSymbolTable symbolTable;

    @Getter
    private final List<SemanticError> errors;

    @Getter
    private final List<SemanticWarning> warnings;

    public IJVMSemanticAnalyzer()
    {
        this.symbolTable = new IJVMSymbolTable();
        this.errors = new ArrayList<>();
        this.warnings = new ArrayList<>();
    }

    /**
     * Runs semantic analysis on an IJVM parse tree.
     *
     * @param tree The root parse tree ({@link IJVMParser.ProgramContext})
     */
    public void analyze(@Nullable ParseTree tree)
    {
        errors.clear();
        warnings.clear();
        symbolTable.clear();

        if (tree instanceof IJVMParser.ProgramContext) {
            analyzeProgram((IJVMParser.ProgramContext) tree);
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
    public Void visitProgram(IJVMParser.ProgramContext ctx)
    {
        analyzeProgram(ctx);
        return null;
    }

    private void analyzeProgram(IJVMParser.ProgramContext ctx)
    {
        // Pass 1: Global constants and method signatures
        if (ctx.constantBlock() != null) {
            collectConstants(ctx.constantBlock());
        }

        List<IJVMParser.MethodBlockContext> methodBlocks = ctx.methodBlock() != null
                ? ctx.methodBlock()
                : Collections.emptyList();

        Set<IJVMParser.MethodBlockContext> duplicateMethodBlocks = collectMethodSignatures(methodBlocks);

        // Pass 2: Per-block .var blocks, local variables, and label declarations
        List<BlockUnit> units = new ArrayList<>();

        if (ctx.mainBlock() != null) {
            units.add(collectMainBlock(ctx.mainBlock()));
        }

        for (IJVMParser.MethodBlockContext methodBlock : methodBlocks)
        {
            if (methodBlock.methodDecl() == null || methodBlock.methodDecl().ID() == null) {
                continue;
            }
            boolean isDuplicate = duplicateMethodBlocks.contains(methodBlock);
            units.add(collectMethodBlock(methodBlock, isDuplicate));
        }

        // Pass 3: Instruction validation, CFG dataflow, and unused-symbol checks
        for (BlockUnit unit : units) {
            analyzeBlock(unit);
        }

        reportGlobalUnusedSymbols();
    }

    // -------------------------------------------------------------------------
    // Pass 1: Global declarations
    // -------------------------------------------------------------------------

    private void collectConstants(IJVMParser.ConstantBlockContext ctx)
    {
        List<IJVMParser.ConstantDeclContext> decls = ctx.constantDecl();
        if (decls == null) {
            return;
        }

        for (IJVMParser.ConstantDeclContext decl : decls)
        {
            if (decl == null || decl.ID() == null || decl.NUM() == null) {
                continue;
            }

            String name = decl.ID().getText();
            Token idToken = decl.ID().getSymbol();

            ConstantEntry existing = symbolTable.lookupConstant(name);
            if (existing != null) {
                addError("Constant '" + name + "' is already defined (first defined at line " + existing.getLine() + ")",
                        idToken);
                continue;
            }

            Integer value = parseInteger(decl.NUM().getText());
            if (value == null) {
                addError("Invalid integer value '" + decl.NUM().getText() + "' for constant '" + name + "'",
                        decl.NUM().getSymbol());
                continue;
            }

            symbolTable.defineConstant(name, value, idToken);
        }
    }

    private Set<IJVMParser.MethodBlockContext> collectMethodSignatures(List<IJVMParser.MethodBlockContext> methodBlocks)
    {
        Set<IJVMParser.MethodBlockContext> duplicates = Collections.newSetFromMap(new IdentityHashMap<>());

        for (IJVMParser.MethodBlockContext block : methodBlocks)
        {
            IJVMParser.MethodDeclContext decl = block.methodDecl();
            if (decl == null || decl.ID() == null) {
                continue;
            }

            String name = decl.ID().getText();
            Token idToken = decl.ID().getSymbol();

            if (IJVMSymbolTable.MAIN_SCOPE.equals(name)) {
                addError("Method cannot be named 'main'", idToken);
                duplicates.add(block);
                continue;
            }

            MethodEntry existing = symbolTable.lookupMethod(name);
            if (existing != null) {
                addError("Method '" + name + "' is already defined (first defined at line " + existing.getLine() + ")",
                        idToken);
                duplicates.add(block);
                continue;
            }

            MethodEntry similarCase = symbolTable.lookupMethodCaseInsensitive(name);
            if (similarCase != null && !similarCase.getName().equals(name)) {
                addWarning("Method '" + name + "' differs only in case from method '" + similarCase.getName()
                        + "' (defined at line " + similarCase.getLine() + ")", idToken);
            }

            List<String> params = new ArrayList<>();
            if (decl.paramList() != null) {
                Set<String> seen = new HashSet<>();
                for (TerminalNode paramNode : decl.paramList().ID())
                {
                    String paramName = paramNode.getText();
                    if (!seen.add(paramName)) {
                        addError("Duplicate parameter '" + paramName + "' in method '" + name + "'",
                                paramNode.getSymbol());
                    }
                    else {
                        params.add(paramName);
                    }
                }
            }

            symbolTable.defineMethod(name, params, idToken);
        }

        return duplicates;
    }

    // -------------------------------------------------------------------------
    // Pass 2: Local variables, .var block rules, and label collection
    // -------------------------------------------------------------------------

    private BlockUnit collectMainBlock(IJVMParser.MainBlockContext ctx)
    {
        ScopeTable scope = symbolTable.createScope(IJVMSymbolTable.MAIN_SCOPE);
        collectVarBlocksInOrder(ctx, scope, IJVMSymbolTable.MAIN_SCOPE);

        List<IJVMParser.StatementContext> statements = ctx.statement() != null
                ? ctx.statement()
                : Collections.emptyList();
        collectLabels(statements, scope);

        return new BlockUnit(IJVMSymbolTable.MAIN_SCOPE, true, ctx, null, statements, scope);
    }

    private BlockUnit collectMethodBlock(IJVMParser.MethodBlockContext ctx, boolean isDuplicate)
    {
        IJVMParser.MethodDeclContext decl = ctx.methodDecl();
        String methodName = decl.ID().getText();

        ScopeTable scope = isDuplicate
                ? new ScopeTable(methodName)
                : symbolTable.createScope(methodName);

        // Register parameters in declaration order (skipping duplicates already reported in Pass 1)
        if (decl.paramList() != null) {
            for (TerminalNode paramNode : decl.paramList().ID())
            {
                String paramName = paramNode.getText();
                if (scope.lookupVariable(paramName) == null) {
                    scope.defineVariable(paramName, true, paramNode.getSymbol());
                }
            }
        }

        collectVarBlocksInOrder(ctx, scope, methodName);

        List<IJVMParser.StatementContext> statements = ctx.statement() != null
                ? ctx.statement()
                : Collections.emptyList();
        collectLabels(statements, scope);

        return new BlockUnit(methodName, false, ctx, decl, statements, scope);
    }

    private void collectVarBlocksInOrder(ParserRuleContext blockCtx, ScopeTable scope, String blockName)
    {
        boolean seenStatement = false;
        boolean seenVarBlock = false;

        for (int i = 0; i < blockCtx.getChildCount(); i++)
        {
            ParseTree child = blockCtx.getChild(i);

            if (child instanceof IJVMParser.StatementContext) {
                seenStatement = true;
            }
            else if (child instanceof IJVMParser.VarBlockContext) {
                IJVMParser.VarBlockContext varBlock = (IJVMParser.VarBlockContext) child;

                if (seenStatement) {
                    addError(".var blocks must be defined at the top of methods/main before any instructions",
                            varBlock.getStart());
                }
                else if (seenVarBlock) {
                    addError("Only one .var block is allowed per method/main block", varBlock.getStart());
                }

                seenVarBlock = true;
                collectVarDeclarations(varBlock, scope);
            }
        }

        if (scope.getVariableCount() > MAX_LOCAL_SLOTS) {
            addWarning("Block '" + blockName + "' declares " + scope.getVariableCount()
                    + " parameters/variables, exceeding the 8-bit IJVM local index limit (" + MAX_LOCAL_SLOTS + ")",
                    blockCtx.getStart());
        }
    }

    private void collectVarDeclarations(IJVMParser.VarBlockContext varBlock, ScopeTable scope)
    {
        List<IJVMParser.VarDeclContext> decls = varBlock.varDecl();
        if (decls == null) {
            return;
        }

        for (IJVMParser.VarDeclContext decl : decls)
        {
            if (decl == null || decl.ID() == null) {
                continue;
            }

            String varName = decl.ID().getText();
            Token token = decl.ID().getSymbol();
            VariableEntry existing = scope.lookupVariable(varName);

            if (existing != null) {
                if (existing.isParameter()) {
                    addError("Variable '" + varName + "' in .var block conflicts with a method parameter", token);
                }
                else {
                    addError("Variable '" + varName + "' is already defined in this scope (first defined at line "
                            + existing.getLine() + ")", token);
                }
                continue;
            }

            scope.defineVariable(varName, false, token);
        }
    }

    private void collectLabels(List<IJVMParser.StatementContext> statements, ScopeTable scope)
    {
        for (int i = 0; i < statements.size(); i++)
        {
            IJVMParser.StatementContext stmt = statements.get(i);
            if (stmt.labelDecl() == null || stmt.labelDecl().ID() == null) {
                continue;
            }

            String labelName = stmt.labelDecl().ID().getText();
            Token token = stmt.labelDecl().ID().getSymbol();

            LabelEntry existing = scope.lookupLabel(labelName);
            if (existing != null) {
                addError("Label '" + labelName + "' is already defined in this scope (first defined at line "
                        + existing.getLine() + ")", token);
                continue;
            }

            scope.defineLabel(labelName, i, token);
        }
    }

    // -------------------------------------------------------------------------
    // Pass 3: Instruction validation + CFG dataflow analysis
    // -------------------------------------------------------------------------

    private void analyzeBlock(BlockUnit unit)
    {
        List<IJVMParser.StatementContext> statements = unit.statements;
        int n = statements.size();

        // 1. Validate static operands & symbols on ALL statements (even unreachable ones)
        for (IJVMParser.StatementContext stmt : statements) {
            if (stmt.instruction() != null) {
                validateInstructionStatics(stmt.instruction(), unit);
            }
        }

        if (n == 0) {
            if (!unit.isMain && unit.methodDecl != null) {
                addError("Method must end with IRETURN", unit.methodDecl.getStop());
            }
            reportBlockUnusedSymbols(unit.scopeTable);
            return;
        }

        // 2. Build CFG edges (nodes 0..n-1, synthetic EXIT node = n)
        int[][] successors = buildControlFlowGraph(statements, unit.scopeTable);

        // 3. Reachability analysis
        boolean[] reachable = new boolean[n];
        boolean exitReachable = computeReachability(successors, n, reachable);

        reportUnreachableCode(statements, reachable);

        // 4. Verify IRETURN paths in methods
        if (!unit.isMain && unit.methodDecl != null) {
            verifyMethodReturnPaths(unit, reachable, exitReachable);
        }

        // 5. Definite-assignment dataflow (forward MUST analysis over reachable nodes)
        BitSet[] inInit = computeDefiniteAssignment(statements, successors, unit.scopeTable, reachable);
        checkVariableInitialization(statements, unit.scopeTable, reachable, inInit);

        // 6. Minimum stack-depth dataflow (forward analysis over reachable nodes)
        int[] inDepth = computeMinStackDepth(statements, successors, reachable);
        checkStackUnderflow(statements, reachable, inDepth);

        // 7. Block-local unused labels and variables
        reportBlockUnusedSymbols(unit.scopeTable);
    }

    private void validateInstructionStatics(IJVMParser.InstructionContext ctx, BlockUnit unit)
    {
        ScopeTable scope = unit.scopeTable;

        if (ctx.zeroArgInstr() != null) {
            if (ctx.zeroArgInstr().IRETURN() != null && unit.isMain) {
                addError("IRETURN cannot be used in .main block", ctx.zeroArgInstr().IRETURN().getSymbol());
            }
            return;
        }

        if (ctx.byteArgInstr() != null) {
            IJVMParser.ByteArgInstrContext byteCtx = ctx.byteArgInstr();
            String op = byteCtx.BIPUSH() != null ? "BIPUSH" : "IINC";

            if (byteCtx.NUM() != null) {
                String raw = byteCtx.NUM().getText();
                Integer value = parseInteger(raw);
                if (value == null) {
                    addError("Invalid integer value '" + raw + "' for " + op, byteCtx.NUM().getSymbol());
                }
                else if (!isWithinByteRange(raw, value)) {
                    addWarning("Argument " + value + " for " + op
                            + " is outside the signed 8-bit byte range (-128..127)", byteCtx.NUM().getSymbol());
                }
            }

            if (byteCtx.IINC() != null && byteCtx.ID() != null) {
                VariableEntry var = resolveVariable(byteCtx.ID(), scope);
                if (var != null) {
                    var.markRead();
                    var.markWritten();
                }
            }
            return;
        }

        if (ctx.varArgInstr() != null) {
            IJVMParser.VarArgInstrContext varCtx = ctx.varArgInstr();
            VariableEntry var = resolveVariable(varCtx.ID(), scope);
            if (var != null) {
                if (varCtx.ILOAD() != null) {
                    var.markRead();
                }
                else if (varCtx.ISTORE() != null) {
                    var.markWritten();
                }
            }
            return;
        }

        if (ctx.constantArgInstr() != null) {
            TerminalNode idNode = ctx.constantArgInstr().ID();
            String constName = idNode.getText();
            ConstantEntry entry = symbolTable.lookupConstant(constName);

            if (entry == null) {
                addError(formatUndefinedConstant(constName, scope), idNode.getSymbol());
            }
            else {
                symbolTable.markConstantReferenced(constName);
            }
            return;
        }

        if (ctx.methodArgInstr() != null) {
            TerminalNode idNode = ctx.methodArgInstr().ID();
            String methodName = idNode.getText();

            if (IJVMSymbolTable.MAIN_SCOPE.equals(methodName)) {
                addError("Cannot invoke 'main' with INVOKEVIRTUAL", idNode.getSymbol());
                return;
            }

            MethodEntry entry = symbolTable.lookupMethod(methodName);
            if (entry == null) {
                addError(formatUndefinedMethod(methodName, scope), idNode.getSymbol());
            }
            else {
                symbolTable.markMethodReferenced(methodName);
            }
            return;
        }

        if (ctx.jumpInstr() != null) {
            TerminalNode idNode = ctx.jumpInstr().ID();
            String labelName = idNode.getText();
            LabelEntry label = scope.lookupLabel(labelName);

            if (label == null) {
                addError(formatUndefinedLabel(labelName, scope), idNode.getSymbol());
            }
            else {
                label.markReferenced();
            }
        }
    }

    @Nullable
    private VariableEntry resolveVariable(TerminalNode idNode, ScopeTable scope)
    {
        String varName = idNode.getText();
        VariableEntry entry = scope.lookupVariable(varName);
        if (entry != null) {
            return entry;
        }

        addError(formatUndefinedVariable(varName, scope), idNode.getSymbol());
        return null;
    }

    // -------------------------------------------------------------------------
    // Control-flow graph and dataflow passes
    // -------------------------------------------------------------------------

    private int[][] buildControlFlowGraph(List<IJVMParser.StatementContext> statements, ScopeTable scope)
    {
        int n = statements.size();
        int[][] successors = new int[n][];

        for (int i = 0; i < n; i++)
        {
            IJVMParser.StatementContext stmt = statements.get(i);
            IJVMParser.InstructionContext instr = stmt.instruction();

            if (instr == null) {
                // Label declaration falls through to the next statement
                successors[i] = new int[] { i + 1 };
                continue;
            }

            if (instr.zeroArgInstr() != null) {
                IJVMParser.ZeroArgInstrContext zero = instr.zeroArgInstr();
                if (zero.IRETURN() != null || zero.HALT() != null || zero.ERR() != null) {
                    successors[i] = new int[0];
                    continue;
                }
            }

            if (instr.jumpInstr() != null) {
                IJVMParser.JumpInstrContext jump = instr.jumpInstr();
                LabelEntry target = scope.lookupLabel(jump.ID().getText());

                if (jump.GOTO() != null) {
                    successors[i] = target != null
                            ? new int[] { target.getStatementIndex() }
                            : new int[0];
                }
                else {
                    successors[i] = target != null
                            ? new int[] { i + 1, target.getStatementIndex() }
                            : new int[] { i + 1 };
                }
                continue;
            }

            successors[i] = new int[] { i + 1 };
        }

        return successors;
    }

    private boolean computeReachability(int[][] successors, int n, boolean[] reachable)
    {
        boolean exitReachable = false;
        Deque<Integer> queue = new ArrayDeque<>();
        reachable[0] = true;
        queue.add(0);

        while (!queue.isEmpty())
        {
            int u = queue.poll();
            for (int v : successors[u])
            {
                if (v == n) {
                    exitReachable = true;
                }
                else if (!reachable[v]) {
                    reachable[v] = true;
                    queue.add(v);
                }
            }
        }

        return exitReachable;
    }

    private void reportUnreachableCode(List<IJVMParser.StatementContext> statements, boolean[] reachable)
    {
        boolean inUnreachableRun = false;

        for (int i = 0; i < statements.size(); i++)
        {
            if (reachable[i]) {
                inUnreachableRun = false;
                continue;
            }

            IJVMParser.StatementContext stmt = statements.get(i);
            if (stmt.instruction() != null && !inUnreachableRun) {
                addWarning("Unreachable code", stmt.instruction().getStart());
                inUnreachableRun = true;
            }
        }
    }

    private void verifyMethodReturnPaths(BlockUnit unit, boolean[] reachable, boolean exitReachable)
    {
        boolean hasReachableIReturn = false;

        for (int i = 0; i < unit.statements.size(); i++)
        {
            if (isIReturn(unit.statements.get(i)) && reachable[i]) {
                hasReachableIReturn = true;
                break;
            }
        }

        Token reportToken = unit.methodDecl != null ? unit.methodDecl.getStop() : unit.blockCtx.getStart();

        if (exitReachable) {
            if (!hasReachableIReturn) {
                addError("Method must end with IRETURN", reportToken);
            }
            else {
                addError("Not all control flow paths in method '" + unit.name + "' end with IRETURN", reportToken);
            }
        }
        else if (!hasReachableIReturn) {
            addWarning("Method '" + unit.name + "' never executes IRETURN", reportToken);
        }
    }

    private BitSet[] computeDefiniteAssignment(List<IJVMParser.StatementContext> statements,
                                               int[][] successors,
                                               ScopeTable scope,
                                               boolean[] reachable)
    {
        int n = statements.size();
        int varCount = scope.getVariableCount();
        BitSet[] inInit = new BitSet[n];

        if (varCount == 0) {
            return inInit;
        }

        BitSet entryInit = new BitSet(varCount);
        for (VariableEntry entry : scope.getVariables()) {
            if (entry.isParameter()) {
                entryInit.set(entry.getSlotIndex());
            }
        }

        inInit[0] = (BitSet) entryInit.clone();

        Deque<Integer> worklist = new ArrayDeque<>();
        boolean[] inQueue = new boolean[n];
        worklist.add(0);
        inQueue[0] = true;

        while (!worklist.isEmpty())
        {
            int u = worklist.poll();
            inQueue[u] = false;

            BitSet out = (BitSet) inInit[u].clone();
            IJVMParser.InstructionContext instr = statements.get(u).instruction();

            if (instr != null && instr.varArgInstr() != null && instr.varArgInstr().ISTORE() != null) {
                VariableEntry stored = scope.lookupVariable(instr.varArgInstr().ID().getText());
                if (stored != null) {
                    out.set(stored.getSlotIndex());
                }
            }

            for (int v : successors[u])
            {
                if (v == n || !reachable[v]) {
                    continue;
                }

                if (inInit[v] == null) {
                    inInit[v] = (BitSet) out.clone();
                    if (!inQueue[v]) {
                        worklist.add(v);
                        inQueue[v] = true;
                    }
                }
                else {
                    BitSet before = (BitSet) inInit[v].clone();
                    inInit[v].and(out);
                    if (!inInit[v].equals(before) && !inQueue[v]) {
                        worklist.add(v);
                        inQueue[v] = true;
                    }
                }
            }
        }

        return inInit;
    }

    private void checkVariableInitialization(List<IJVMParser.StatementContext> statements,
                                             ScopeTable scope,
                                             boolean[] reachable,
                                             BitSet[] inInit)
    {
        if (scope.getVariableCount() == 0) {
            return;
        }

        for (int i = 0; i < statements.size(); i++)
        {
            if (!reachable[i] || inInit[i] == null) {
                continue;
            }

            IJVMParser.InstructionContext instr = statements.get(i).instruction();
            if (instr == null) {
                continue;
            }

            if (instr.varArgInstr() != null && instr.varArgInstr().ILOAD() != null) {
                TerminalNode idNode = instr.varArgInstr().ID();
                VariableEntry var = scope.lookupVariable(idNode.getText());
                if (var != null && !inInit[i].get(var.getSlotIndex())) {
                    addError("Variable '" + var.getName() + "' may not have been initialized before use",
                            idNode.getSymbol());
                }
            }
            else if (instr.byteArgInstr() != null && instr.byteArgInstr().IINC() != null) {
                TerminalNode idNode = instr.byteArgInstr().ID();
                VariableEntry var = scope.lookupVariable(idNode.getText());
                if (var != null && !inInit[i].get(var.getSlotIndex())) {
                    addError("Variable '" + var.getName() + "' may not have been initialized before increment",
                            idNode.getSymbol());
                }
            }
        }
    }

    private int[] computeMinStackDepth(List<IJVMParser.StatementContext> statements,
                                       int[][] successors,
                                       boolean[] reachable)
    {
        int n = statements.size();
        int[] inDepth = new int[n];
        Arrays.fill(inDepth, Integer.MAX_VALUE);
        inDepth[0] = 0;

        Deque<Integer> worklist = new ArrayDeque<>();
        boolean[] inQueue = new boolean[n];
        worklist.add(0);
        inQueue[0] = true;

        while (!worklist.isEmpty())
        {
            int u = worklist.poll();
            inQueue[u] = false;

            StackEffect effect = getStackEffect(statements.get(u));
            int out = Math.min(MAX_STACK_TRACK, Math.max(0, inDepth[u] - effect.pops) + effect.pushes);

            for (int v : successors[u])
            {
                if (v == n || !reachable[v]) {
                    continue;
                }

                if (out < inDepth[v]) {
                    inDepth[v] = out;
                    if (!inQueue[v]) {
                        worklist.add(v);
                        inQueue[v] = true;
                    }
                }
            }
        }

        return inDepth;
    }

    private void checkStackUnderflow(List<IJVMParser.StatementContext> statements,
                                     boolean[] reachable,
                                     int[] inDepth)
    {
        for (int i = 0; i < statements.size(); i++)
        {
            if (!reachable[i]) {
                continue;
            }

            IJVMParser.InstructionContext instr = statements.get(i).instruction();
            if (instr == null) {
                continue;
            }

            StackEffect effect = getStackEffect(statements.get(i));
            if (inDepth[i] >= effect.pops) {
                continue;
            }

            if (instr.methodArgInstr() != null) {
                String methodName = instr.methodArgInstr().ID().getText();
                addWarning("Stack underflow: Not enough values on stack for method call '" + methodName
                        + "'. Expected " + effect.pops + " (including OBJREF), found " + inDepth[i],
                        instr.methodArgInstr().INVOKEVIRTUAL().getSymbol());
            }
            else {
                String opName = instr.getStart().getText().toUpperCase(Locale.ROOT);
                String plural = effect.pops == 1 ? "value" : "values";
                addWarning("Stack underflow: " + opName + " requires " + effect.pops + " " + plural
                        + " on the stack, found " + inDepth[i], instr.getStart());
            }
        }
    }

    private StackEffect getStackEffect(IJVMParser.StatementContext stmt)
    {
        IJVMParser.InstructionContext instr = stmt.instruction();
        if (instr == null) {
            return new StackEffect(0, 0);
        }

        if (instr.zeroArgInstr() != null) {
            IJVMParser.ZeroArgInstrContext z = instr.zeroArgInstr();
            if (z.IADD() != null || z.ISUB() != null || z.IAND() != null || z.IOR() != null) {
                return new StackEffect(2, 1);
            }
            if (z.SWAP() != null) {
                return new StackEffect(2, 2);
            }
            if (z.DUP() != null) {
                return new StackEffect(1, 2);
            }
            if (z.POP() != null || z.OUT() != null || z.IRETURN() != null) {
                return new StackEffect(1, 0);
            }
            if (z.IN() != null) {
                return new StackEffect(0, 1);
            }
            return new StackEffect(0, 0); // HALT, NOP, ERR
        }

        if (instr.byteArgInstr() != null) {
            if (instr.byteArgInstr().BIPUSH() != null) {
                return new StackEffect(0, 1);
            }
            return new StackEffect(0, 0); // IINC
        }

        if (instr.varArgInstr() != null) {
            if (instr.varArgInstr().ILOAD() != null) {
                return new StackEffect(0, 1);
            }
            return new StackEffect(1, 0); // ISTORE
        }

        if (instr.constantArgInstr() != null) {
            return new StackEffect(0, 1); // LDC_W
        }

        if (instr.methodArgInstr() != null) {
            MethodEntry method = symbolTable.lookupMethod(instr.methodArgInstr().ID().getText());
            int required = method != null ? method.getParameterCount() + 1 : 1;
            return new StackEffect(required, 1);
        }

        if (instr.jumpInstr() != null) {
            IJVMParser.JumpInstrContext j = instr.jumpInstr();
            if (j.IFEQ() != null || j.IFLT() != null) {
                return new StackEffect(1, 0);
            }
            if (j.IF_ICMPEQ() != null) {
                return new StackEffect(2, 0);
            }
            return new StackEffect(0, 0); // GOTO
        }

        return new StackEffect(0, 0);
    }

    private boolean isIReturn(IJVMParser.StatementContext stmt)
    {
        return stmt.instruction() != null
                && stmt.instruction().zeroArgInstr() != null
                && stmt.instruction().zeroArgInstr().IRETURN() != null;
    }

    // -------------------------------------------------------------------------
    // Unused symbol reporting
    // -------------------------------------------------------------------------

    private void reportBlockUnusedSymbols(ScopeTable scope)
    {
        for (LabelEntry label : scope.getLabels()) {
            if (!label.isReferenced()) {
                addWarning("Label '" + label.getName() + "' is defined but never referenced",
                        label.getDeclarationToken());
            }
        }

        for (VariableEntry var : scope.getVariables()) {
            if (var.isParameter()) {
                continue;
            }
            if (!var.isRead() && !var.isWritten()) {
                addWarning("Variable '" + var.getName() + "' is declared but never used",
                        var.getDeclarationToken());
            }
            else if (var.isWritten() && !var.isRead()) {
                addWarning("Variable '" + var.getName() + "' is assigned but never read",
                        var.getDeclarationToken());
            }
        }
    }

    private void reportGlobalUnusedSymbols()
    {
        for (ConstantEntry constant : symbolTable.getConstants()) {
            if (!constant.isReferenced()) {
                addWarning("Constant '" + constant.getName() + "' is defined but never referenced",
                        constant.getDeclarationToken());
            }
        }

        for (MethodEntry method : symbolTable.getMethods()) {
            if (!method.isReferenced()) {
                addWarning("Method '" + method.getName() + "' is defined but never called",
                        method.getDeclarationToken());
            }
        }
    }

    // -------------------------------------------------------------------------
    // Diagnostic formatting and numeric parsing helpers
    // -------------------------------------------------------------------------

    private String formatUndefinedVariable(String name, ScopeTable scope)
    {
        VariableEntry similar = scope.lookupVariableCaseInsensitive(name);
        if (similar != null && !similar.getName().equals(name)) {
            return "Variable '" + name + "' is not defined (did you mean '" + similar.getName()
                    + "'? Variable names are case-sensitive)";
        }

        if (symbolTable.lookupConstant(name) != null) {
            return "Symbol '" + name + "' is a constant, not a variable (use LDC_W to load constants)";
        }

        if (symbolTable.lookupMethod(name) != null) {
            return "Symbol '" + name + "' is a method, not a variable";
        }

        if (scope.lookupLabel(name) != null) {
            return "Symbol '" + name + "' is a label, not a variable";
        }

        return "Variable '" + name + "' is not defined";
    }

    private String formatUndefinedConstant(String name, ScopeTable scope)
    {
        if (scope.lookupVariable(name) != null) {
            return "Symbol '" + name + "' is a variable, not a constant (use ILOAD to load variables)";
        }

        if (symbolTable.lookupMethod(name) != null) {
            return "Symbol '" + name + "' is a method, not a constant";
        }

        return "Constant '" + name + "' is not defined";
    }

    private String formatUndefinedMethod(String name, ScopeTable scope)
    {
        MethodEntry similar = symbolTable.lookupMethodCaseInsensitive(name);
        if (similar != null && !similar.getName().equals(name)) {
            return "Method '" + name + "' is not defined (did you mean '" + similar.getName()
                    + "'? Method names are case-sensitive)";
        }

        if (scope.lookupVariable(name) != null) {
            return "Symbol '" + name + "' is a variable, not a method";
        }

        if (symbolTable.lookupConstant(name) != null) {
            return "Symbol '" + name + "' is a constant, not a method";
        }

        return "Method '" + name + "' is not defined";
    }

    private String formatUndefinedLabel(String name, ScopeTable scope)
    {
        LabelEntry similar = scope.lookupLabelCaseInsensitive(name);
        if (similar != null && !similar.getName().equals(name)) {
            return "Label '" + name + "' is not defined in this scope (did you mean '" + similar.getName()
                    + "'? Label names are case-sensitive)";
        }

        String otherScope = symbolTable.findLabelScopeExcluding(name, scope.getScopeName());
        if (otherScope != null) {
            return "Label '" + name + "' is not defined in this scope (it is defined in '" + otherScope + "')";
        }

        return "Label '" + name + "' is not defined in this scope";
    }

    /**
     * Parses a decimal, hexadecimal ({@code 0x1A}), or octal ({@code o17}) integer literal,
     * matching {@code Utils.parseInt}.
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

        try {
            if (trimmed.startsWith("0x") || trimmed.startsWith("0X")) {
                if (trimmed.length() <= 2) {
                    return null;
                }
                return Integer.parseInt(trimmed.substring(2), 16);
            }

            if (trimmed.startsWith("o") || trimmed.startsWith("O")) {
                if (trimmed.length() <= 1) {
                    return null;
                }
                return Integer.parseInt(trimmed.substring(1), 8);
            }

            return Integer.parseInt(trimmed);
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean isWithinByteRange(String rawText, int value)
    {
        String trimmed = rawText.trim();
        if (trimmed.startsWith("0x") || trimmed.startsWith("0X")
                || trimmed.startsWith("o") || trimmed.startsWith("O")) {
            return value >= 0 && value <= 0xFF;
        }
        return value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE;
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
