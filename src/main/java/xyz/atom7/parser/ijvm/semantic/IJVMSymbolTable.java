package xyz.atom7.parser.ijvm.semantic;

import lombok.Getter;
import org.antlr.v4.runtime.Token;
import org.jetbrains.annotations.Nullable;
import xyz.atom7.api.parser.semantic.SymbolTable;

import java.util.*;

/**
 * Symbol table for IJVM semantic analysis with separated namespaces matching {@code IJVMProgram}:
 * <ul>
 *   <li>Constants ({@code .constant}): global, case-insensitive</li>
 *   <li>Methods ({@code .method}): global, case-sensitive</li>
 *   <li>Variables (parameters and {@code .var} locals): per-scope, case-sensitive</li>
 *   <li>Labels ({@code label:}): per-scope, case-sensitive</li>
 * </ul>
 */
public class IJVMSymbolTable extends SymbolTable
{
    public static final String MAIN_SCOPE = "main";

    /**
     * Global constant entry from a {@code .constant} block.
     */
    @Getter
    public static final class ConstantEntry
    {
        private final String name;
        private final int value;
        @Nullable
        private final Token declarationToken;
        private boolean referenced;

        public ConstantEntry(String name, int value, @Nullable Token declarationToken)
        {
            this.name = name;
            this.value = value;
            this.declarationToken = declarationToken;
            this.referenced = false;
        }

        public int getLine()
        {
            return declarationToken != null ? declarationToken.getLine() : -1;
        }

        void markReferenced()
        {
            this.referenced = true;
        }
    }

    /**
     * Global method signature entry from a {@code .method} header.
     */
    @Getter
    public static final class MethodEntry
    {
        private final String name;
        private final List<String> parameters;
        @Nullable
        private final Token declarationToken;
        private boolean referenced;

        public MethodEntry(String name, List<String> parameters, @Nullable Token declarationToken)
        {
            this.name = name;
            this.parameters = Collections.unmodifiableList(new ArrayList<>(parameters));
            this.declarationToken = declarationToken;
            this.referenced = false;
        }

        public int getParameterCount()
        {
            return parameters.size();
        }

        public int getLine()
        {
            return declarationToken != null ? declarationToken.getLine() : -1;
        }

        void markReferenced()
        {
            this.referenced = true;
        }
    }

    /**
     * Local variable or parameter entry within {@code .main} or a {@code .method}.
     */
    @Getter
    public static final class VariableEntry
    {
        private final String name;
        private final int slotIndex;
        private final boolean parameter;
        @Nullable
        private final Token declarationToken;
        private boolean read;
        private boolean written;

        public VariableEntry(String name, int slotIndex, boolean parameter, @Nullable Token declarationToken)
        {
            this.name = name;
            this.slotIndex = slotIndex;
            this.parameter = parameter;
            this.declarationToken = declarationToken;
            this.read = false;
            this.written = parameter;
        }

        public int getLine()
        {
            return declarationToken != null ? declarationToken.getLine() : -1;
        }

        public void markRead()
        {
            this.read = true;
        }

        public void markWritten()
        {
            this.written = true;
        }
    }

    /**
     * Label entry within {@code .main} or a {@code .method}.
     */
    @Getter
    public static final class LabelEntry
    {
        private final String name;
        private final int statementIndex;
        @Nullable
        private final Token declarationToken;
        private boolean referenced;

        public LabelEntry(String name, int statementIndex, @Nullable Token declarationToken)
        {
            this.name = name;
            this.statementIndex = statementIndex;
            this.declarationToken = declarationToken;
            this.referenced = false;
        }

        public int getLine()
        {
            return declarationToken != null ? declarationToken.getLine() : -1;
        }

        public void markReferenced()
        {
            this.referenced = true;
        }
    }

    /**
     * Local scope table holding variables and labels for {@code .main} or a single {@code .method}.
     */
    public static final class ScopeTable
    {
        @Getter
        private final String scopeName;
        private final Map<String, VariableEntry> variables = new LinkedHashMap<>();
        private final Map<String, VariableEntry> variableLowerCase = new HashMap<>();
        private final Map<String, LabelEntry> labels = new LinkedHashMap<>();
        private final Map<String, LabelEntry> labelLowerCase = new HashMap<>();

        public ScopeTable(String scopeName)
        {
            this.scopeName = scopeName;
        }

        public VariableEntry defineVariable(String name, boolean parameter, @Nullable Token token)
        {
            VariableEntry entry = new VariableEntry(name, variables.size(), parameter, token);
            variables.put(name, entry);
            variableLowerCase.putIfAbsent(name.toLowerCase(Locale.ROOT), entry);
            return entry;
        }

        @Nullable
        public VariableEntry lookupVariable(String name)
        {
            return variables.get(name);
        }

        @Nullable
        public VariableEntry lookupVariableCaseInsensitive(String name)
        {
            return variableLowerCase.get(name.toLowerCase(Locale.ROOT));
        }

        public int getVariableCount()
        {
            return variables.size();
        }

        public Collection<VariableEntry> getVariables()
        {
            return Collections.unmodifiableCollection(variables.values());
        }

        public LabelEntry defineLabel(String name, int statementIndex, @Nullable Token token)
        {
            LabelEntry entry = new LabelEntry(name, statementIndex, token);
            labels.put(name, entry);
            labelLowerCase.putIfAbsent(name.toLowerCase(Locale.ROOT), entry);
            return entry;
        }

        @Nullable
        public LabelEntry lookupLabel(String name)
        {
            return labels.get(name);
        }

        @Nullable
        public LabelEntry lookupLabelCaseInsensitive(String name)
        {
            return labelLowerCase.get(name.toLowerCase(Locale.ROOT));
        }

        public Collection<LabelEntry> getLabels()
        {
            return Collections.unmodifiableCollection(labels.values());
        }
    }

    private final Map<String, ConstantEntry> constants = new LinkedHashMap<>();
    private final Map<String, MethodEntry> methods = new LinkedHashMap<>();
    private final Map<String, MethodEntry> methodLowerCase = new HashMap<>();
    private final Map<String, ScopeTable> scopes = new LinkedHashMap<>();

    /**
     * Clears all constants, methods, and scopes.
     */
    public void clear()
    {
        constants.clear();
        methods.clear();
        methodLowerCase.clear();
        scopes.clear();
    }

    // -------------------------------------------------------------------------
    // Constants (global, case-insensitive)
    // -------------------------------------------------------------------------

    public ConstantEntry defineConstant(String name, int value, @Nullable Token token)
    {
        ConstantEntry entry = new ConstantEntry(name, value, token);
        constants.put(name.toUpperCase(Locale.ROOT), entry);
        return entry;
    }

    @Nullable
    public ConstantEntry lookupConstant(String name)
    {
        return constants.get(name.toUpperCase(Locale.ROOT));
    }

    public void markConstantReferenced(String name)
    {
        ConstantEntry entry = lookupConstant(name);
        if (entry != null) {
            entry.markReferenced();
        }
    }

    public Collection<ConstantEntry> getConstants()
    {
        return Collections.unmodifiableCollection(constants.values());
    }

    // -------------------------------------------------------------------------
    // Methods (global, case-sensitive)
    // -------------------------------------------------------------------------

    public MethodEntry defineMethod(String name, List<String> parameters, @Nullable Token token)
    {
        MethodEntry entry = new MethodEntry(name, parameters, token);
        methods.put(name, entry);
        methodLowerCase.putIfAbsent(name.toLowerCase(Locale.ROOT), entry);
        return entry;
    }

    @Nullable
    public MethodEntry lookupMethod(String name)
    {
        return methods.get(name);
    }

    @Nullable
    public MethodEntry lookupMethodCaseInsensitive(String name)
    {
        return methodLowerCase.get(name.toLowerCase(Locale.ROOT));
    }

    public void markMethodReferenced(String name)
    {
        MethodEntry entry = methods.get(name);
        if (entry != null) {
            entry.markReferenced();
        }
    }

    public Collection<MethodEntry> getMethods()
    {
        return Collections.unmodifiableCollection(methods.values());
    }

    // -------------------------------------------------------------------------
    // Scopes (main + methods)
    // -------------------------------------------------------------------------

    public ScopeTable createScope(String scopeName)
    {
        ScopeTable scope = new ScopeTable(scopeName);
        scopes.put(scopeName, scope);
        return scope;
    }

    @Nullable
    public ScopeTable getScope(String scopeName)
    {
        return scopes.get(scopeName);
    }

    /**
     * Searches other scopes for a label with the given name to produce clearer error messages.
     */
    @Nullable
    public String findLabelScopeExcluding(String labelName, String excludedScope)
    {
        for (ScopeTable scope : scopes.values()) {
            if (!scope.getScopeName().equals(excludedScope) && scope.lookupLabel(labelName) != null) {
                return scope.getScopeName();
            }
        }
        return null;
    }
}
