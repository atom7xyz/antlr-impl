! 8088 Assembly Program (as88 style) to reverse a byte array in place and print it
! Output: 5 4 3 2 1

_PRINTF = 127
_EXIT = 1

.SECT.TEXT
main:
    MOV BX, arr
    MOV SI, 0
    MOV DI, format-arr
    DEC DI

rev_loop:
    CMP SI, DI
    JGE rev_done
    MOVB AL, (BX)(SI)
    MOVB AH, (BX)(DI)
    MOVB (BX)(SI), AH
    MOVB (BX)(DI), AL
    INC SI
    DEC DI
    JMP rev_loop

rev_done:
    MOV CX, format-arr
    MOV SI, 0

print_loop:
    XOR AX, AX
    MOVB AL, (BX)(SI)
    PUSH AX
    PUSH format
    PUSH _PRINTF
    SYS
    INC SI
    LOOP print_loop

    PUSH 0
    PUSH _EXIT
    SYS

.SECT.DATA
arr: .BYTE 1, 2, 3, 4, 5
format: .ASCII "%d \0"
