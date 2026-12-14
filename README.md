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

`mvn package` builds an executable fat JAR at `target/antlr-impl-1.2.0-jar-with-dependencies.jar`. Prebuilt JARs are also published under GitHub Releases.

## Usage

```bash
java -jar target/antlr-impl-1.2.0-jar-with-dependencies.jar [options]
```

Options:

- `-parse`, `-interpret`: run parsing/semantic analysis only, or parse and execute
- `-ijvm`, `-asm8088`: target language
- `-file <path>`: path to the source file
- `-d`, `-debug`: print parser/semantic diagnostics and debug output
- `-trace`: print execution trace snapshots

Examples:

```bash
# Parse and check an IJVM program
java -jar target/antlr-impl-1.2.0-jar-with-dependencies.jar -parse -ijvm -d \
  -file "src/main/resources/examples/ijvm/ijvm_test_1_(13-06-2023).jas"

# Interpret an 8088 program with execution tracing
java -jar target/antlr-impl-1.2.0-jar-with-dependencies.jar -interpret -asm8088 -trace \
  -file src/main/resources/examples/8088/8088_test_fibonacci.asm
```

## License

[GNU GPL v3](LICENSE)
