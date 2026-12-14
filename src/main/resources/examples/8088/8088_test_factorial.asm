// 8088 Assembly Program to compute factorial of a single-digit number n (0..5)
// Input: n
// Output: n!

_PRINTF = 127
_GETCHAR = 117
_EXIT = 1

.SECT .TEXT
main:
    PUSH _GETCHAR
    SYS
    SUBB AL, 0x30
    XORB AH, AH
    CALL factorial

    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

factorial:
    PUSH BP
    MOV BP, SP
    PUSH CX

    MOV CX, AX
    MOV AX, 1
    JCXZ fact_done

fact_loop:
    MUL CL
    LOOP fact_loop

fact_done:
    POP CX
    POP BP
    RET

.SECT .DATA
    format: .ASCII "%d \0"
