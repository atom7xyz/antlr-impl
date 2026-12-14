! 8088 Assembly Program (as88 style) to count even bytes in an array
! Output: 4

_PRINTF = 127
_EXIT = 1

.SECT.TEXT
main:
    PUSH arr
    PUSH format-arr
    CALL count_even

    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

count_even:
    PUSH BP
    MOV BP, SP
    MOV SI, 6(BP) ! array pointer
    MOV CX, 4(BP) ! length
    MOV BX, 0
    XOR AX, AX

even_loop:
    MOVB DL, (BX)(SI)
    ANDB DL, 1
    CMPB DL, 0
    JNE skip_odd
    INCB AL

skip_odd:
    INC BX
    LOOP even_loop

    MOV SP, BP
    POP BP
    RET

.SECT.DATA
arr: .BYTE 2, 5, 8, 11, 14, 7, 6
format: .ASCII "%d \0"
