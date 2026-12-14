// 8088 Assembly Program to compute 1 + 2 + ... + n
// Input: n
// Output: sum from 1 to n

_PRINTF = 127
_GETCHAR = 117
_EXIT = 1

.SECT .TEXT
main:
    PUSH _GETCHAR
    SYS
    SUBB AL, 0x30
    XOR CX, CX
    MOVB CL, AL
    XOR AX, AX
    JCXZ sum_done

sum_loop:
    ADD AX, CX
    LOOP sum_loop

sum_done:
    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

.SECT .DATA
    format: .ASCII "%d \0"
