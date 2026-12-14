// 8088 Assembly Program to count the number of set bits (popcount) in input digit n
// Input: n (e.g. 7 -> 3)
// Output: number of 1-bits in n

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

bit_loop:
    CMPB AL, 0
    JE bit_done

    MOVB BL, AL
    ANDB BL, 1
    ADDB CL, BL
    DIVB DL
    JMP bit_loop

bit_done:
    PUSH CX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

.SECT .DATA
    format: .ASCII "%d \0"
