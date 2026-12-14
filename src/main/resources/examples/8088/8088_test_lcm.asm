// 8088 Assembly Program to compute LCM(a, b) = (a * b) / GCD(a, b)
// Input: a;b;
// Output: LCM(a, b)

_PRINTF = 127
_GETCHAR = 117
_EXIT = 1

.SECT .TEXT
main:
    PUSH _GETCHAR
    SYS
    SUBB AL, 0x30
    MOVB [num_a], AL
    PUSH _GETCHAR
    SYS

    PUSH _GETCHAR
    SYS
    SUBB AL, 0x30
    MOVB [num_b], AL
    PUSH _GETCHAR
    SYS

    MOVB AL, [num_a]
    MOVB BL, [num_b]
    CALL gcd
    MOVB CL, AL

    MOVB AL, [num_a]
    MOVB BL, [num_b]
    MUL BL
    DIV CL
    XORB AH, AH

    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

gcd:
    CMPB BL, 0
    JE gcd_done
    XORB AH, AH
    DIVB BL
    MOVB AL, BL
    MOVB BL, AH
    JMP gcd

gcd_done:
    RET

.SECT .DATA
    format: .ASCII "%d \0"

.SECT .BSS
    num_a: .SPACE 1
    num_b: .SPACE 1
