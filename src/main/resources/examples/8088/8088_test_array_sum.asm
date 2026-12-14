! 8088 Assembly Program (as88 style) to sum elements of a byte array
! Output: 25

_PRINTF = 127
_EXIT = 1

.SECT.TEXT
main:
    PUSH arr
    PUSH format-arr
    CALL sum_array

    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS

    PUSH 0
    PUSH _EXIT
    SYS

sum_array:
    PUSH BP
    MOV BP, SP
    MOV SI, 6(BP) ! array pointer
    MOV CX, 4(BP) ! length
    MOV BX, 0
    XOR AX, AX
    XOR DX, DX

sum_loop:
    MOVB DL, (BX)(SI)
    ADD AX, DX
    INC BX
    LOOP sum_loop

    MOV SP, BP
    POP BP
    RET

.SECT.DATA
arr: .BYTE 3, 7, 2, 9, 4
format: .ASCII "%d \0"
