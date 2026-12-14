// 8088 Assembly Program to compute base^exp for small integers
// Input: base;exp;
// Output: base^exp

_PRINTF = 127
_GETCHAR = 117
_EXIT = 1

.SECT .TEXT
main:
    PUSH _GETCHAR
    SYS
    SUBB AL, 0x30
    MOVB [base], AL
    PUSH _GETCHAR
    SYS

    PUSH _GETCHAR
    SYS
    SUBB AL, 0x30
    MOVB [exp], AL
    PUSH _GETCHAR
    SYS

    MOVB BL, [base]
    XOR CX, CX
    MOVB CL, [exp]
    MOV AX, 1
    JCXZ pow_done

pow_loop:
    MUL BL
    LOOP pow_loop

pow_done:
    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

.SECT .DATA
    format: .ASCII "%d \0"

.SECT .BSS
    base: .SPACE 1
    exp: .SPACE 1
