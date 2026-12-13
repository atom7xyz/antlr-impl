# antlr-impl

A Java 11 / ANTLR 4 lexer, parser, semantic analyzer, interpreter, and execution tracer for subsets of the **IJVM** and **Intel 8088** assembly instruction sets. Developed as part of the `assembly-stdio` project and used as the backend for [Assembly-UI](https://github.com/MarkTheRealCoder/Assembly-UI).

## Requirements

- Java 11+
- Maven

## Build & Test

```bash
mvn test
mvn package
```

`mvn package` builds an executable fat JAR at `target/antlr-impl-1.1.0-jar-with-dependencies.jar`. Prebuilt JARs are also published under GitHub Releases.

## Usage

```bash
java -jar target/antlr-impl-1.1.0-jar-with-dependencies.jar [options]
```

Options:

- `-parse`, `-interpret` — run parsing/semantic analysis only, or parse and execute
- `-ijvm`, `-asm8088` — target language
- `-file <path>` — path to the source file
- `-d`, `-debug` — print parser/semantic diagnostics and debug output
- `-trace` — print execution trace snapshots

Examples:

```bash
# Parse and check an IJVM program
java -jar target/antlr-impl-1.1.0-jar-with-dependencies.jar -parse -ijvm -d \
  -file "src/main/resources/examples/ijvm/ijvm_test_1_(13-06-2023).jas"

# Interpret an 8088 program with execution tracing
java -jar target/antlr-impl-1.1.0-jar-with-dependencies.jar -interpret -asm8088 -trace \
  -file src/main/resources/examples/8088/8088_test_fibonacci.asm
```

## Structure

- `src/main/antlr4/` — ANTLR 4 lexer and parser grammars for IJVM and 8088
- `src/main/java/xyz/atom7/parser/` — parsers and semantic analyzers
- `src/main/java/xyz/atom7/interpreter/` — IJVM and 8088 interpreters
- `src/main/java/xyz/atom7/tracer/` — step-by-step execution tracers
- `src/main/java/xyz/atom7/bridge/` — `DebugSession` API (step, run, input, state deltas) for external clients
- `src/main/resources/examples/` — sample IJVM (`.jas`) and 8088 (`.asm`) programs
- `src/main/resources/LaTeX/antlr-impl.pdf` — technical report detailing the architecture and supported instruction sets

## License

[GNU GPL v3](LICENSE)
