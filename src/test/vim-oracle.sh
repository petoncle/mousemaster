#!/bin/bash
# Runs vim 9.2 on a page from a start position, and prints the text, the line and the
# character of the cursor, and the registers that are not empty: the expected result of a
# sequence test.
# incsearch is on, as the vim mode puts the target on the match while a search is typed.
# Each command is typed with its own feedkeys(), so a command that fails does not stop the next
# ones, as a key of the vim mode does not. An Escape must end its command: in one feedkeys(), vim
# can read Escape and the next key as one Alt key. A command is in the notation of a double-quoted
# string of vim: \<C-j>, \<BS>, \<CR>.
# Usage: vim-oracle.sh <page file> <line> <character> <command>...
page=$1
line=$2
character=$3
shift 3
script=$(mktemp)
output=$(mktemp)
{
    printf '%s\n' "set incsearch"
    printf '%s\n' "call test_override('char_avail', 1)"
    printf '%s\n' "call setcursorcharpos($line, $character)"
    for command in "$@"; do
        printf '%s\n' "call feedkeys(\"$command\", 'tx')"
    done
    printf '%s\n' "let names = filter(split('\"0123456789-abcdefghijklmnopqrstuvwxyz', '\\zs'), 'getreg(v:val) != \"\"')"
    printf '%s\n' "let registers = map(names, '\"register \" . v:val . \" \" . getregtype(v:val) . \" \" . string(getreg(v:val))')"
    printf '%s\n' "call writefile(getline(1, '\$') + ['cursor ' . line('.') . ' ' . charcol('.')] + registers, '$output')"
    printf '%s\n' "qa!"
} > "$script"
vim -N -u NONE -i NONE -es -S "$script" "$page"
cat "$output"
rm "$script" "$output"
