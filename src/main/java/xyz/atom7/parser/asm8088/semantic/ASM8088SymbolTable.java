package xyz.atom7.parser.asm8088.semantic;

import lombok.Getter;
import org.antlr.v4.runtime.Token;
import org.jetbrains.annotations.Nullable;
import xyz.atom7.api.parser.semantic.SymbolTable;

import java.util.*;

/**
 * Symbol table for 8088 assembly semantic analysis.
 * Tracks constants and section-scoped labels with exact case-sensitive lookup
 * (matching the 8088 interpreter) plus case-insensitive suggestions for diagnostics.
 */
public class ASM8088SymbolTable extends SymbolTable
{
    /**
     * Memory sections supported in 8088 assembly programs.
     */
    @Getter
    public enum Section
    {
        TEXT(".TEXT"),
        DATA(".DATA"),
        BSS(".BSS");

        private final String directive;

        Section(String directive)
        {
            this.directive = directive;
        }

        @Override
        public String toString()
        {
            return directive;
        }
    }

    /**
     * Symbol kinds in 8088 assembly.
     */
    public enum SymbolType
    {
        CODE_LABEL,
        DATA_LABEL,
        UNSECTIONED_LABEL,
        CONSTANT
    }

    /**
     * Metadata for a declared symbol.
     */
    @Getter
    public static final class SymbolEntry
    {
        private final String name;
        private final SymbolType type;
        @Nullable
        private final Section section;
        @Nullable
        private final Token declarationToken;
        @Nullable
        private final Integer value;
        private final boolean hasDirective;
        private boolean referenced;

        public SymbolEntry(String name,
                           SymbolType type,
                           @Nullable Section section,
                           @Nullable Token declarationToken,
                           @Nullable Integer value,
                           boolean hasDirective)
        {
            this.name = name;
            this.type = type;
            this.section = section;
            this.declarationToken = declarationToken;
            this.value = value;
            this.hasDirective = hasDirective;
            this.referenced = false;
        }

        public boolean isLabel()
        {
            return type == SymbolType.CODE_LABEL
                    || type == SymbolType.DATA_LABEL
                    || type == SymbolType.UNSECTIONED_LABEL;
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

    private final Map<String, SymbolEntry> symbols = new LinkedHashMap<>();
    private final Map<String, SymbolEntry> lowerCaseIndex = new HashMap<>();

    /**
     * Resets all stored symbols.
     */
    public void clear()
    {
        symbols.clear();
        lowerCaseIndex.clear();
    }

    /**
     * Defines a constant assignment (e.g. {@code _EXIT = 1}).
     *
     * @param name Constant identifier
     * @param value Parsed integer value
     * @param token Declaration token
     * @return The newly created entry
     */
    public SymbolEntry defineConstant(String name, int value, @Nullable Token token)
    {
        SymbolEntry entry = new SymbolEntry(name, SymbolType.CONSTANT, null, token, value, false);
        register(entry);
        return entry;
    }

    /**
     * Defines a label in the given section.
     *
     * @param name Label identifier
     * @param section Section in which the label is declared, or {@code null} if outside any section
     * @param hasDirective Whether a data directive appears on the same line
     * @param token Declaration token
     * @return The newly created entry
     */
    public SymbolEntry defineLabel(String name,
                                   @Nullable Section section,
                                   boolean hasDirective,
                                   @Nullable Token token)
    {
        SymbolType type;
        if (section == Section.TEXT) {
            type = SymbolType.CODE_LABEL;
        }
        else if (section == Section.DATA || section == Section.BSS) {
            type = SymbolType.DATA_LABEL;
        }
        else {
            type = SymbolType.UNSECTIONED_LABEL;
        }

        SymbolEntry entry = new SymbolEntry(name, type, section, token, null, hasDirective);
        register(entry);
        return entry;
    }

    private void register(SymbolEntry entry)
    {
        symbols.put(entry.getName(), entry);
        lowerCaseIndex.putIfAbsent(entry.getName().toLowerCase(Locale.ROOT), entry);
    }

    /**
     * Exact case-sensitive symbol lookup.
     */
    @Nullable
    public SymbolEntry lookup(String name)
    {
        return symbols.get(name);
    }

    /**
     * Case-insensitive lookup used only to suggest likely spelling fixes.
     */
    @Nullable
    public SymbolEntry lookupCaseInsensitive(String name)
    {
        return lowerCaseIndex.get(name.toLowerCase(Locale.ROOT));
    }

    /**
     * Checks whether a symbol with this exact name is defined.
     */
    public boolean exists(String name)
    {
        return symbols.containsKey(name);
    }

    /**
     * Marks a defined symbol as referenced.
     */
    public void markReferenced(String name)
    {
        SymbolEntry entry = symbols.get(name);
        if (entry != null) {
            entry.markReferenced();
        }
    }

    /**
     * Returns all declared labels that were never referenced, in declaration order.
     */
    public List<SymbolEntry> getUnreferencedLabels()
    {
        List<SymbolEntry> result = new ArrayList<>();
        for (SymbolEntry entry : symbols.values()) {
            if (entry.isLabel() && !entry.isReferenced()) {
                result.add(entry);
            }
        }
        return result;
    }

    /**
     * Returns an unmodifiable view of all defined symbols in declaration order.
     */
    public Collection<SymbolEntry> getAllSymbols()
    {
        return Collections.unmodifiableCollection(symbols.values());
    }
}
