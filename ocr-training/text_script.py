"""The classes of the script model, in the order of its outputs: the scripts of the readers, then
no-text. The script of a line comes from its text. Hangul is korean, kana and ideographs are cjk,
Arabic and Hebrew letters are arabic, and Thai letters are thai. Anything else is latin-cyrillic. A
no-text line, such as an icon, has the text NO_TEXT, U+2400."""

SCRIPTS = ["latin-cyrillic", "cjk", "korean", "arabic", "thai", "no-text"]
NO_TEXT = "\u2400"


def script_index(text):
    if text == NO_TEXT:
        return SCRIPTS.index("no-text")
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
