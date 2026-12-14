// 8088 Assembly Program to count Collatz steps until n reaches 1
// Input: n (e.g. 6 -> 8 steps)
// Output: number of steps

_PRINTF = 127
_GETCHAR = 117
_EXIT = 1

.SECT .TEXT
main:
    PUSH _GETCHAR
    SYS
    SUBB AL, 0x30
    XOR CX, CX
    MOVB DL, 2

collatz_loop:
    CMPB AL, 1
    JE collatz_done

    MOVB BL, AL
    ANDB BL, 1
    CMPB BL, 0
    JE is_even

    MOVB BL, 3
    MULB BL
    INCB AL
    JMP next_step

is_even:
    DIVB DL

next_step:
    INC CX
    JMP collatz_loop

collatz_done:
    PUSH CX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

.SECT .DATA
    format: .ASCII "%d \0"
