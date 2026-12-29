"""Writes v6.txt, the characters of the PP-OCRv6 tiny reader, and v6-without-cjk-and-hangul.txt,
its characters outside the CJK and Hangul blocks. It also writes runs/v6.pt, a TinyReader
checkpoint with its weights, to start the readers of other scripts from.

make_v6.py <PP-OCRv6_tiny_rec.yml>
"""

import os
import re
import sys

import torch

characters = []
lines = open(sys.argv[1], encoding="utf-8").read().split("character_dict:")[1].split("\n")[1:]
for line in lines:
    match = re.match(r"\s*- (.*)$", line)
    if not match:
        break
    value = match.group(1).strip()
    if value.startswith("'") and value.endswith("'"):
        value = value[1:-1].replace("''", "'")
    characters.append(value)
open("v6.txt", "w", encoding="utf-8", newline="\n").write(
    "".join(character + "\n" for character in characters)
)
print(len(characters), "characters")
CJK_AND_HANGUL = [
    (0x2E80, 0x9FFF),
    (0xAC00, 0xD7AF),
    (0xF900, 0xFAFF),
    (0xFF00, 0xFFEF),
    (0x20000, 0x10FFFF),
]
characters_without_cjk_and_hangul = [
    character
    for character in characters
    if len(character) == 1
    and not any(low <= ord(character) <= high for low, high in CJK_AND_HANGUL)
]
open("v6-without-cjk-and-hangul.txt", "w", encoding="utf-8", newline="\n").write(
    "".join(character + "\n" for character in characters_without_cjk_and_hangul)
)
print(len(characters_without_cjk_and_hangul), "characters outside the CJK and Hangul blocks")

os.environ["READER_CHARACTERS"] = "v6.txt"
from transformers import PPOCRV6TinyRecForTextRecognition

from tiny_reader import CLASS_COUNT, TinyReader

model = TinyReader()
head = PPOCRV6TinyRecForTextRecognition.from_pretrained(
    "PaddlePaddle/PP-OCRv6_tiny_rec_safetensors"
).head
assert head.fc2.weight.shape[0] == CLASS_COUNT, (head.fc2.weight.shape, CLASS_COUNT)
with torch.no_grad():
    model.fc2.weight.copy_(head.fc2.weight)
    model.fc2.bias.copy_(head.fc2.bias)
os.makedirs("runs", exist_ok=True)
torch.save(model.state_dict(), "runs/v6.pt")
