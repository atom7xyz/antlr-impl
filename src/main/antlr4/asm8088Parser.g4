parser grammar asm8088Parser;

@header {
package xyz.atom7.parser;
}

options {
    tokenVocab = asm8088Lexer;
}

// Program structure
program: NEWLINE* line* EOF;

// Lines in the program
line
    : labelDecl statement? (NEWLINE | EOF)  // Label followed by optional statement
    | assignment (NEWLINE | EOF)
    | section (NEWLINE | EOF)
    | statement (NEWLINE | EOF)
    | NEWLINE
    ;

// Assignment of constants/variables
assignment: ID EQUAL (HEX | NUM | OCT);

// Section directives
section: SECT (DATA | TEXT | BSS);

// Label declaration
labelDecl: ID COLON;

// Statements
statement: instruction | directive;

// Instructions with optional operands
instruction: mnemonic operandList?;

// Group instructions by their operand requirements and types
mnemonic:
      // No operand instructions
      RET | HLT | NOP

      // Single operand instructions
    | INC | DEC | PUSH | POP | CALL | JMP | NOT | MUL | DIV
    | JE | JZ | JNE | JNZ | JG | JNLE | JGE | JNL | JL | JNGE | JLE | JNG
    | JB | JNAE | JBE | JNA | JA | JNBE | JAE | JNB | JS | JNS | JO | JNO
    | JP | JPE | JNP | JPO | JC | JNC | JCXZ | LOOP

      // Two operand instructions (most common)
    | MOV | ADD | ADC | SUB | SBB | CMP | AND | OR | XOR

      // Byte instructions
    | MOVB | ADDB | ADCB | SUBB | SBBB | MULB | DIVB | INCB | DECB | CMPB | ANDB | ORB | XORB | NOTB

      // System call
    | SYS
    ;

// List of operands with validation based on instruction type
operandList:
      operand                               // Single operand
    | operand COMMA operand                 // Two operands
    | operand COMMA operand COMMA operand   // Three operands (rare, for some variants)
    ;

// Operand types
operand
    : register
    | memory
    | immediate
    | expr
    ;

// Register names
register:
      // 16-bit general purpose registers
      AX | BX | CX | DX | SI | DI | BP | SP
      // 8-bit general purpose registers
    | AL | AH | BL | BH | CL | CH | DL | DH
      // Segment registers
    | CS | DS | ES | SS;

// Immediate value (number or hex)
immediate: HEX | NUM | OCT;

// Arithmetic expressions (e.g., s-v, 5+BP, etc.)
// A negative number right after a term, as in v-2, is a single NUM or OCT token.
expr
    : (ID | NUM | HEX | OCT) ((PLUS | MINUS) (ID | NUM | HEX | OCT) | signedNumber)*
    ;

// Memory addressing modes for 8088 (bracket syntax and as88 parenthesis syntax)
memory
    : LBRACKET memoryExpression RBRACKET                                    // Standard [expression] format
    | LPAREN memoryExpression RPAREN                                        // Parenthesized (expression) format
    | expr? LPAREN register RPAREN LPAREN register RPAREN                   // as88 based-indexed: (BX)(SI), 8(BX)(SI), v1(BX)(SI)
    | expr LPAREN register (PLUS register)? RPAREN                          // as88 offset+reg: 8(BP), -2(BP), v1(BX), 8(BX+SI)
    | expr? LBRACKET register RBRACKET LBRACKET register RBRACKET           // Bracket based-indexed: [BX][SI], 8[BX][SI], v1[BX][SI]
    | expr LBRACKET register (PLUS register)? RBRACKET                      // Bracket offset+reg: 8[BP], -2[BP], v1[BX], 8[BX+SI]
    ;

// Memory expression inside brackets/parentheses
memoryExpression
    : immediate                                          // Direct addressing [1234h]
    | register                                           // Register indirect [BX]
    | register PLUS immediate                            // Based with displacement [BX+8]
    | register MINUS immediate                           // Based with negative displacement [BX - 8]
    | register signedNumber                              // Based with negative displacement [BX-8]
    | immediate PLUS register                            // Displacement + base [8+BX]
    | register PLUS register                             // Based indexed [BX+SI]
    | register PLUS register PLUS immediate              // Based indexed with displacement [BX+SI+8]
    | register PLUS register MINUS immediate             // Based indexed with negative displacement [BX+SI - 8]
    | register PLUS register signedNumber                // Based indexed with negative displacement [BX+SI-8]
    | immediate PLUS register PLUS register              // Displacement + based indexed [8+BX+SI]
    | ID                                                 // Label reference [label]
    | ID PLUS immediate                                  // Label + offset [label+4]
    | ID MINUS immediate                                 // Label - offset [label - 4]
    | ID signedNumber                                    // Label - offset [label-4]
    | ID PLUS register MINUS immediate                   // Label + register - offset [label+BX - 4]
    | ID PLUS register signedNumber                      // Label + register - offset [label+BX-4]
    | register PLUS ID MINUS immediate                   // Register + label - offset [BX+label - 4]
    | register PLUS ID signedNumber                      // Register + label - offset [BX+label-4]
    | ID PLUS register                                   // Label + register [label+BX]
    | ID PLUS register PLUS immediate                    // Label + register + offset [label+BX+4]
    | register PLUS ID                                   // Register + label [BX+label]
    | register PLUS ID PLUS immediate                    // Register + label + offset [BX+label+4]
    | register PLUS register PLUS ID                     // Based indexed + label [BX+SI+label]
    ;

// Data directives (.BYTE, .ASCII, .SPACE)
directive
    : BYTE valueList
    | ASCII STRING
    | SPACE NUM
    ;

// List of values for .BYTE directive
valueList: (HEX | NUM | OCT) (COMMA (HEX | NUM | OCT))*;

// A negative number, lexed as one token. A positive number here would join two terms without an operator.
signedNumber: {_input.LT(1).getText().startsWith("-")}? (NUM | OCT);