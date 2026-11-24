"""The scripts of the readers, in the order of the outputs of the script model. The script of a line
comes from its text. Hangul is korean, kana and ideographs are cjk, Arabic and Hebrew letters are
arabic, and Thai letters are thai. Anything else is latin-cyrillic."""

SCRIPTS = ["latin-cyrillic", "cjk", "korean", "arabic", "thai"]


def script_index(text):
    if any("가" <= character <= "힣" or "ㄱ" <= character <= "ㆎ" for character in text):
        return SCRIPTS.index("korean")
    if any(
        "぀" <= character <= "ヿ" or "㐀" <= character <= "鿿" or ord(character) >= 0x20000
        for character in text
    ):
        return SCRIPTS.index("cjk")
    if any("؀" <= character <= "ۿ" or "\u0590" <= character <= "\u05ff" for character in text):
        return SCRIPTS.index("arabic")
    if any("฀" <= character <= "๿" for character in text):
        return SCRIPTS.index("thai")
    return SCRIPTS.index("latin-cyrillic")
