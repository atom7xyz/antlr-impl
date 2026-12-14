! 8088 Assembly Program (as88 style) to find the maximum value in a byte array
! Output: 23

_PRINTF = 127
_EXIT = 1

.SECT.TEXT
main:
    PUSH arr
    PUSH format-arr
    CALL find_max

    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

find_max:
    PUSH BP
    MOV BP, SP
    MOV SI, 6(BP) ! array pointer
    MOV CX, 4(BP) ! length
    MOV BX, 0
    XOR AX, AX
    MOVB AL, (BX)(SI)

max_loop:
    MOVB DL, (BX)(SI)
    CMPB DL, AL
    JLE next_elem
    MOVB AL, DL

next_elem:
    INC BX
    LOOP max_loop

    MOV SP, BP
    POP BP
    RET

.SECT.DATA
arr: .BYTE 4, 15, 2, 23, 9, 11
format: .ASCII "%d \0"
