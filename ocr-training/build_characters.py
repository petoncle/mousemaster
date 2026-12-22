"""Writes the character files of the readers: latin-cyrillic.txt, cjk.txt, korean.txt, arabic.txt
and thai.txt. latin-cyrillic.txt ends with the other Latin, Greek and Cyrillic letters that the text
of the other European languages has at least twice. arabic.txt ends with the other characters of the
Arabic block that the Persian and Urdu text has at least twice. Then come the Persian digits, and
the Hebrew letters and punctuation."""

import bz2
import collections
import string
import unicodedata


def character_counts(codes):
    count_by_character = collections.Counter()
    for code in codes:
        with bz2.open(f"text/{code}_sentences.tsv.bz2", "rt", encoding="utf-8") as file:
            for line in file:
                fields = line.rstrip("\n").split("\t")
                if len(fields) > 2:
                    count_by_character.update(unicodedata.normalize("NFC", fields[2]))
    return count_by_character


def write(path, characters):
    characters = [
        character
        for character in dict.fromkeys(characters)
        if len(character) == 1 and not character.isspace()
    ]
    open(path, "w", encoding="utf-8", newline="\n").write(
        "".join(character + "\n" for character in characters)
    )
    print(path, len(characters))


v6_characters_without_cjk_and_hangul = (
    open("v6-without-cjk-and-hangul.txt", encoding="utf-8").read().splitlines()
)
vietnamese = [
    unicodedata.normalize("NFC", base + tone)
    for base in "aăâeêioôơuưyAĂÂEÊIOÔƠUƯY"
    for tone in ["̀", "́", "̉", "̃", "̣"]
] + list("ăâêôơưđĂÂÊÔƠƯĐ")
cyrillic = [chr(code_point) for code_point in range(0x410, 0x450)] + list("ЁёЄєІіЇїҐґ")
european_letters = [
    character
    for character, count in character_counts(
        [
            "hun",
            "fin",
            "est",
            "lvs",
            "lit",
            "slk",
            "slv",
            "hrv",
            "bos",
            "srp",
            "cat",
            "glg",
            "eus",
            "isl",
            "gle",
            "cym",
            "mlt",
            "sqi",
            "afr",
            "bul",
            "mkd",
            "bel",
            "ell",
        ]
    ).most_common()
    if count >= 2
    and unicodedata.category(character).startswith("L")
    and (
        ord(character) < 0x250
        or 0x370 <= ord(character) <= 0x4FF
        or 0x1E00 <= ord(character) <= 0x1EFF
    )
]
write(
    "latin-cyrillic.txt",
    v6_characters_without_cjk_and_hangul
    + vietnamese
    + cyrillic
    + list("șțȘȚ„‚¡№")
    + european_letters,
)

ascii_characters = [character for character in string.printable if not character.isspace()]
punctuation = list("·‘’“”…–—«»•※~×÷°€£¥")
cjk_ranges = [
    (0x3040, 0x30FF),
    (0x3400, 0x4DBF),
    (0x4E00, 0x9FFF),
    (0xF900, 0xFAFF),
    (0x20000, 0x2FFFF),
    (0x3000, 0x303F),
    (0xFF00, 0xFFEF),
]
ppocrv5_characters = [
    character
    for character in open("ppocrv5_dict.txt", encoding="utf-8").read().split("\n")
    if character
]
cjk_characters = [
    character
    for character, count in character_counts(["cmn", "yue", "jpn"]).most_common()
    if count >= 2 and any(low <= ord(character) <= high for low, high in cjk_ranges)
]
write("cjk.txt", ascii_characters + punctuation + ppocrv5_characters + cjk_characters)

hangul = [chr(code_point) for code_point in range(0xAC00, 0xD7A4)] + [
    chr(code_point) for code_point in range(0x3131, 0x3164)
]
write("korean.txt", ascii_characters + punctuation + hangul)

arabic = [
    character
    for character, count in character_counts(["ara", "arz"]).most_common()
    if count >= 2 and 0x600 <= ord(character) <= 0x6FF
]
persian_urdu = [
    character
    for character, count in character_counts(["pes", "urd"]).most_common()
    if count >= 2 and 0x600 <= ord(character) <= 0x6FF
]
hebrew = [chr(code_point) for code_point in range(0x5D0, 0x5EB)] + list("־׳״")
write(
    "arabic.txt",
    ascii_characters
    + punctuation
    + arabic
    + [chr(code_point) for code_point in range(0x660, 0x66A)]
    + list("،؛؟")
    + persian_urdu
    + [chr(code_point) for code_point in range(0x6F0, 0x6FA)]
    + hebrew,
)

thai = [
    chr(code_point)
    for code_point in range(0xE01, 0xE5C)
    if unicodedata.category(chr(code_point)) != "Cn"
]
write("thai.txt", ascii_characters + punctuation + thai)
