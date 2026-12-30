"""Renders pages of random screen text with Chrome and writes one crop per line, with its text.

generate_lines.py <output directory> <page count> <seed> [characters file] [text codes, comma
separated]

With LINES_ONE_CASE set, each line is all capitals or all lowercase. With LINES_SHORT set, each line
keeps 1 to 3 of its words in a row, as in menus and buttons. With LINES_NUMBERS set, each line is 1
to 4 numbers, prices, counters, dates or words.

Numbers take the separators of many languages, with no-break and narrow no-break spaces. The labels
have plain spaces.

LINES_WEB_FONTS is a list of style sheets of fetch_fonts.py, comma separated. Each is named after
the script whose lines take its fonts half of the time: thai.css, arabic.css, hebrew.css,
cyrillic.css, and latin.css for the other lines.

Most lines come from the sentences of text/*.txt. The other lines are code, words, numbers, dates,
addresses, accented words, Greek letters and random characters. Each line takes a language of
text/*.txt as its lang attribute. Fonts then draw the letter forms of that language, such as the
Bulgarian forms of Cyrillic.
"""

import glob
import io
import os
import random
import re
import string
import sys

import langcodes
from PIL import Image
from bidi import get_display
from playwright.sync_api import sync_playwright

output, page_count, seed = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
random.seed(seed)
characters = (
    open(sys.argv[4] if len(sys.argv) > 4 else "v6-without-cjk-and-hangul.txt", encoding="utf-8")
    .read()
    .split("\n")[:-1]
)
known = set(characters) | {" "}
codes = (
    sys.argv[5].split(",")
    if len(sys.argv) > 5
    else [os.path.basename(path)[:-4] for path in glob.glob("text/*.txt")]
)
languages = [
    (
        langcodes.standardize_tag(code.split("_")[0], macro=True),
        [
            sentence
            for sentence in open(f"text/{code}.txt", encoding="utf-8").read().split("\n")[:-1]
            if all(character in known for character in sentence)
        ],
    )
    for code in sorted(codes)
]
languages = [(language, sentences) for language, sentences in languages if sentences]
ideographic = [
    character
    for character in characters
    if "\u3040" <= character <= "\u30ff"
    or "\u3400" <= character <= "\u9fff"
    or ord(character) >= 0x20000
    or "\uac00" <= character <= "\ud7a3"
]
greek = [character for character in characters if "\u0370" <= character <= "\u03ff"]
variants_by_letter = {
    letter: [variant for variant in variants if variant in known]
    for letter, variants in {
        "a": "àáâãäåāăą",
        "e": "èéêëēėęě",
        "i": "ìíîïīį",
        "o": "òóôõöøō",
        "u": "ùúûüūůű",
        "c": "çćč",
        "n": "ñńň",
        "s": "śšş",
        "z": "źżž",
        "y": "ýÿ",
        "l": "ł",
        "d": "ď",
        "r": "ř",
        "t": "ť",
        "g": "ğ",
    }.items()
}

FONTS = [
    "Segoe UI",
    "Segoe UI Light",
    "Segoe UI Semibold",
    "Arial",
    "Arial Narrow",
    "Calibri",
    "Cambria",
    "Candara",
    "Consolas",
    "Constantia",
    "Corbel",
    "Courier New",
    "Georgia",
    "Tahoma",
    "Times New Roman",
    "Trebuchet MS",
    "Verdana",
    "Lucida Console",
    "Lucida Sans Unicode",
    "Cascadia Code",
    "Cascadia Mono",
    "Bahnschrift",
    "Franklin Gothic Medium",
    "Gill Sans MT",
    "Palatino Linotype",
    "Sitka Text",
    "Comic Sans MS",
    "Microsoft Sans Serif",
    "Ebrima",
    "Gadugi",
    "Leelawadee UI",
    "Malgun Gothic",
    "Microsoft YaHei",
    "Yu Gothic",
    "system-ui",
    "monospace",
    "serif",
    "sans-serif",
]
CHINESE_FONTS = [
    "Microsoft YaHei",
    "Microsoft YaHei UI",
    "SimSun",
    "SimHei",
    "DengXian",
    "KaiTi",
    "FangSong",
    "Microsoft JhengHei",
    "Microsoft JhengHei UI",
    "MingLiU",
    "PMingLiU",
]
JAPANESE_FONTS = [
    "Yu Gothic",
    "Yu Gothic UI",
    "Meiryo",
    "Meiryo UI",
    "MS Gothic",
    "MS PGothic",
    "MS Mincho",
    "Yu Mincho",
    "BIZ UDGothic",
    "BIZ UDPGothic",
    "UD Digi Kyokasho N-R",
]
KOREAN_FONTS = ["Malgun Gothic", "Gulim", "Dotum", "Batang", "Gungsuh"]
ARABIC_FONTS = [
    "Segoe UI",
    "Arial",
    "Tahoma",
    "Times New Roman",
    "Microsoft Sans Serif",
    "Courier New",
    "Sakkal Majalla",
    "Simplified Arabic",
    "Traditional Arabic",
    "Arabic Typesetting",
    "Aldhabi",
    "Urdu Typesetting",
    "system-ui",
]
HEBREW_FONTS = [
    "Segoe UI",
    "Arial",
    "Tahoma",
    "Times New Roman",
    "David",
    "Miriam",
    "Gisha",
    "Narkisim",
    "Aharoni",
    "Levenim MT",
    "FrankRuehl",
    "Courier New",
    "system-ui",
]
THAI_FONTS = [
    "Leelawadee UI",
    "Leelawadee",
    "Tahoma",
    "Microsoft Sans Serif",
    "Angsana New",
    "Cordia New",
    "Browallia New",
    "DilleniaUPC",
    "Segoe UI",
    "system-ui",
]
if sys.platform == "darwin":
    CHINESE_FONTS = [
        "PingFang SC",
        "PingFang TC",
        "PingFang HK",
        "Songti SC",
        "Songti TC",
        "STHeiti",
        "Heiti SC",
        "Kaiti SC",
        "Hiragino Sans GB",
        "Lantinghei SC",
        "Yuanti SC",
    ]
    JAPANESE_FONTS = [
        "Hiragino Sans",
        "Hiragino Kaku Gothic ProN",
        "Hiragino Mincho ProN",
        "Hiragino Maru Gothic ProN",
        "Osaka",
        "YuGothic",
        "YuMincho",
        "Toppan Bunkyu Gothic",
        "Klee",
    ]
    KOREAN_FONTS = [
        "Apple SD Gothic Neo",
        "AppleGothic",
        "AppleMyungjo",
        "Nanum Gothic",
        "Nanum Myeongjo",
    ]
    ARABIC_FONTS = [
        "SF Arabic",
        "Geeza Pro",
        "Al Nile",
        "Baghdad",
        "Damascus",
        "Al Bayan",
        "Arial",
        "Times New Roman",
        "Tahoma",
        "Diwan Kufi",
        "Farah",
        "KufiStandardGK",
        "Sana",
        "Noto Nastaliq Urdu",
        "system-ui",
    ]
    HEBREW_FONTS = [
        "SF Hebrew",
        "Arial Hebrew",
        "Lucida Grande",
        "Times New Roman",
        "Arial",
        "Tahoma",
        "Corsiva Hebrew",
        "New Peninim MT",
        "Raanana",
        "system-ui",
    ]
    THAI_FONTS = [
        "Thonburi",
        "Ayuthaya",
        "Krungthep",
        "Sathu",
        "Silom",
        "Sukhumvit Set",
        "Tahoma",
        "system-ui",
    ]
    FONTS = [
        "system-ui",
        "-apple-system",
        "Helvetica Neue",
        "Helvetica",
        "Arial",
        "Avenir",
        "Avenir Next",
        "Menlo",
        "Monaco",
        "Courier New",
        "Georgia",
        "Times New Roman",
        "Lucida Grande",
        "Geneva",
        "Verdana",
        "Tahoma",
        "Trebuchet MS",
        "Gill Sans",
        "Optima",
        "Futura",
        "Palatino",
        "Charter",
        "Baskerville",
        "American Typewriter",
        "PT Sans",
        "Iowan Old Style",
        "monospace",
        "serif",
        "sans-serif",
    ]
SCALES = [1, 1, 1.25, 1.5, 1.5, 1.75, 2, 2]
ONE_CASE = bool(os.environ.get("LINES_ONE_CASE"))
SHORT = bool(os.environ.get("LINES_SHORT"))
NUMBERS = bool(os.environ.get("LINES_NUMBERS"))
SPACES = [" ", " ", " "]
CURRENCIES = [
    "$",
    "€",
    "£",
    "¥",
    "Kč",
    "zł",
    "₽",
    "грн",
    "₴",
    "kr",
    "Ft",
    "lei",
    "₫",
    "RM",
    "Rp",
    "฿",
    "₺",
    "R$",
    "CHF",
    "Br",
]


STYLE_SHEET_BY_SCRIPT = {
    os.path.basename(path)[:-4]: open(path, encoding="utf-8").read()
    for path in os.environ.get("LINES_WEB_FONTS", "").split(",")
    if path
}
WEB_FAMILIES_BY_SCRIPT = {
    script: sorted(set(re.findall(r"font-family: '([^']+)'", style_sheet)))
    for script, style_sheet in STYLE_SHEET_BY_SCRIPT.items()
}


def script_fonts(line_text):
    if any("가" <= character <= "힣" or "ㄱ" <= character <= "ㆎ" for character in line_text):
        return KOREAN_FONTS
    if any("぀" <= character <= "ヿ" for character in line_text):
        return JAPANESE_FONTS
    if any("㐀" <= character <= "鿿" or ord(character) >= 0x20000 for character in line_text):
        return CHINESE_FONTS + JAPANESE_FONTS[:4]
    if any("؀" <= character <= "ۿ" for character in line_text):
        script, fonts = "arabic", ARABIC_FONTS
    elif any("\u0590" <= character <= "\u05ff" for character in line_text):
        script, fonts = "hebrew", HEBREW_FONTS
    elif any("฀" <= character <= "๿" for character in line_text):
        script, fonts = "thai", THAI_FONTS
    elif any("Ѐ" <= character <= "ӿ" for character in line_text):
        script, fonts = "cyrillic", FONTS
    else:
        script, fonts = "latin", FONTS
    return (
        WEB_FAMILIES_BY_SCRIPT[script]
        if script in WEB_FAMILIES_BY_SCRIPT and random.random() < 0.5
        else fonts
    )


source_lines, words = [], []
for path in sorted(
    glob.glob(os.path.join(os.path.dirname(os.__file__), "**", "*.py"), recursive=True)
):
    if "test" in path.lower():
        continue
    for line in open(path, encoding="utf-8", errors="ignore"):
        line = " ".join(line.split())
        if 3 <= len(line) <= 100 and all(character in known for character in line):
            source_lines.append(line)
            words.extend(line.split())
words = [word for word in words if len(word) <= 24]
alphabetic_words = [word.strip(".,:;()\"'") for word in words if word.strip(".,:;()\"'").isalpha()]


def number():
    kind = random.random()
    value = random.choice(
        [random.randint(0, 99), random.randint(0, 9999), random.randint(0, 10**7)]
    )
    separator, decimal = random.choice(
        [(",", "."), (",", "."), (".", ","), (" ", ","), (" ", ","), (" ", ","), ("'", ".")]
    )
    if kind < 0.3:
        return f"{value:,}".replace(",", separator)
    if kind < 0.45:
        return f"{random.uniform(0, 1000):.{random.randint(1, 3)}f}".replace(".", decimal)
    if kind < 0.55:
        return f"{random.uniform(0, 100):.1f}".replace(".", decimal) + random.choice(
            ["%", "%", " %", " %"]
        )
    if kind < 0.75:
        amount = f"{random.uniform(0, 50000):,.{random.choice([0, 2, 2])}f}".translate(
            {ord(","): separator, ord("."): decimal}
        )
        currency, space = random.choice(CURRENCIES), random.choice(["", ""] + SPACES)
        return currency + space + amount if random.random() < 0.5 else amount + space + currency
    if kind < 0.85:
        return f"{random.randint(1, 9)}{random.choice(['/', ' / ', ' / '])}{random.randint(1, 20)}"
    return str(value)


def date():
    months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
    long_months = [
        "January",
        "February",
        "March",
        "April",
        "June",
        "July",
        "August",
        "September",
        "October",
        "November",
        "December",
    ]
    days = [
        "Mon",
        "Tue",
        "Wed",
        "Thu",
        "Fri",
        "Sat",
        "Sun",
        "Monday",
        "Tuesday",
        "Wednesday",
        "Thursday",
        "Friday",
    ]
    year, month, day, hour, minute = (
        random.randint(1990, 2030),
        random.randint(1, 12),
        random.randint(1, 28),
        random.randint(0, 23),
        random.randint(0, 59),
    )
    return random.choice(
        [
            f"{day:02d}/{month:02d}/{year}",
            f"{year}-{month:02d}-{day:02d}",
            f"{random.choice(months)} {day}, {year}",
            f"{random.choice(days)}, {random.choice(long_months)} {day}",
            f"{day} {random.choice(months)}",
            f"{hour:02d}:{minute:02d}",
            f"{hour % 12 + 1}:{minute:02d} {random.choice(['AM', 'PM'])}",
            f"{year}-{month:02d}-{day:02d}T{hour:02d}:{minute:02d}:00Z",
            f"{hour}h{minute:02d}",
            "Yesterday",
            "Today",
        ]
    )


def identifier():
    identifier_words = [
        random.choice(alphabetic_words).lower() for _ in range(random.randint(1, 4))
    ]
    style = random.random()
    if style < 0.35:
        name = identifier_words[0] + "".join(word.capitalize() for word in identifier_words[1:])
    elif style < 0.6:
        name = "_".join(identifier_words)
    elif style < 0.7:
        name = "_".join(identifier_words).upper()
    elif style < 0.8:
        name = "".join(word.capitalize() for word in identifier_words)
    else:
        name = "".join(random.choice("lI1|O0o") for _ in range(random.randint(2, 6)))
    return name + random.choice(["", "", "()", "(x)", ".size()", "[0]", ";", ",", " =", "1", "2"])


def address():
    domain = random.choice(alphabetic_words).lower() + random.choice(
        [".com", ".org", ".net", ".io", ".dev", ".fr", ".de"]
    )
    return random.choice(
        [
            f"{random.choice(alphabetic_words).lower()}@{domain}",
            f"https://{domain}/{random.choice(alphabetic_words).lower()}/"
            f"{random.choice(alphabetic_words).lower()}",
            f"https://www.{domain}/?q={random.choice(alphabetic_words).lower()}"
            f"&page={random.randint(1, 9)}",
            f"C:\\Users\\{random.choice(alphabetic_words).lower()}\\"
            f"{random.choice(alphabetic_words)}.{random.choice(['txt', 'log', 'exe', 'png'])}",
            f"/usr/{random.choice(['lib', 'bin', 'share', 'local'])}/"
            f"{random.choice(alphabetic_words).lower()}",
            f"src/{random.choice(alphabetic_words).lower()}/{random.choice(alphabetic_words)}."
            f"{random.choice(['java', 'py', 'ts', 'go', 'rs'])}",
            f"v{random.randint(0, 9)}.{random.randint(0, 20)}.{random.randint(0, 99)}",
            f"0x{random.randint(0, 2 ** 24):X}",
            f"#{random.randint(0, 2 ** 24):06x}",
            random.choice(["Ctrl", "Alt", "Shift", "Ctrl+Shift", "Alt+Shift"])
            + "+"
            + random.choice(string.ascii_uppercase + string.digits + "/"),
        ]
    )


def accent(word):
    return "".join(
        (
            random.choice(variants_by_letter[character.lower()])
            if character.lower() in variants_by_letter
            and variants_by_letter[character.lower()]
            and random.random() < 0.35
            else character
        )
        for character in word
    )


def language_text(sentences):
    if ideographic and random.random() < 0.25:
        return "".join(
            random.choice(ideographic) if random.random() < 0.9 else random.choice(characters)
            for _ in range(random.randint(1, 16))
        )
    sentence = random.choice(sentences)
    kind = random.random()
    if kind < 0.35:
        return sentence
    words = sentence.split()
    if kind < 0.75:
        start = random.randint(0, len(words) - 1)
        fragment = " ".join(words[start : start + random.randint(1, 5)])
        return fragment.strip(".,;:!?…") if random.random() < 0.6 else fragment
    if kind < 0.85:
        word = random.choice(words).strip(".,;:!?…\"'«»„“”")
        return random.choice([word, word.capitalize(), word.upper(), word.lower()])
    return " ".join(
        random.choice([number, date])() if random.random() < 0.4 else random.choice(words)
        for _ in range(random.randint(2, 6))
    )


def text(sentences):
    if NUMBERS:
        return " ".join(
            random.choice([number, number, number, date, lambda: random.choice(words)])()
            for _ in range(random.randint(1, 4))
        )
    if sentences and random.random() < 0.6:
        return language_text(sentences)
    kind = random.random()
    if kind < 0.25:
        line = random.choice(source_lines)
        start = random.randint(0, max(0, len(line) - 10))
        return line[start : start + random.randint(5, 80)].strip()
    if kind < 0.45:
        return " ".join(random.choice(words) for _ in range(random.randint(1, 10)))
    if kind < 0.65:
        return " ".join(
            random.choice(
                [number, date, identifier, address, lambda: random.choice(alphabetic_words)]
            )()
            for _ in range(random.randint(1, 5))
        )
    if kind < 0.73:
        return " ".join(
            accent(random.choice(alphabetic_words)) for _ in range(random.randint(1, 7))
        )
    if kind < 0.80:
        sentence = " ".join(random.choice(alphabetic_words) for _ in range(random.randint(2, 12)))
        return sentence[0].upper() + sentence[1:] + random.choice([".", "", ",", ":", "?", "!"])
    if kind < 0.83 and greek:
        return " ".join(
            "".join(random.choice(greek) for _ in range(random.randint(2, 9)))
            for _ in range(random.randint(1, 4))
        )
    if kind < 0.92:
        return random.choice(
            [
                random.choice(string.ascii_letters + string.digits),
                random.choice(alphabetic_words)[:3],
                str(random.randint(0, 999)),
                random.choice(alphabetic_words).capitalize(),
                random.choice(alphabetic_words).upper(),
                "".join(random.choice(string.punctuation) for _ in range(random.randint(1, 3))),
            ]
        )
    return "".join(
        random.choice(string.ascii_letters + string.digits + string.punctuation + " ")
        for _ in range(random.randint(1, 20))
    ).strip()


def color(dark):
    background = "#" + f"{random.randint(16, 60) if dark else random.randint(225, 255):02x}" * 3
    tint = random.random()
    if tint < 0.2:
        background = "#" + "".join(
            f"{random.randint(10, 70) if dark else random.randint(200, 255):02x}" for _ in range(3)
        )
    contrast = random.random()
    if contrast < 0.55:
        foreground = "#" + f"{random.randint(200, 255) if dark else random.randint(0, 60):02x}" * 3
    elif contrast < 0.75:
        foreground = (
            "#" + f"{random.randint(130, 190) if dark else random.randint(80, 150):02x}" * 3
        )
    elif contrast < 0.9:
        foreground = "#" + "".join(
            f"{random.randint(60, 255) if dark else random.randint(0, 170):02x}" for _ in range(3)
        )
    else:
        background = "#" + "".join(f"{random.randint(0, 200):02x}" for _ in range(3))
        foreground = random.choice(["#ffffff", "#000000"])
    return foreground, background


LAYOUT = """
(lines) => {
  document.body.innerHTML = '';
  const width = innerWidth, height = innerHeight;
  let x = 8, y = 8, rowHeight = 0;
  const placed = [];
  for (const line of lines) {
    const element = document.createElement('span');
    element.textContent = line.text;
    element.dir = 'auto';
    element.lang = line.language;
    Object.assign(element.style, {position: 'absolute', whiteSpace: 'pre', font: line.font,
      color: line.foreground, background: line.chip ? line.background : 'transparent',
      padding: line.chip ? line.padding : '0', letterSpacing: line.spacing,
      textDecoration: line.underline ? 'underline' : 'none', borderRadius: '4px'});
    document.body.appendChild(element);
    let box = element.getBoundingClientRect();
    if (box.width > width - 16) { element.remove(); continue; }
    if (x + box.width > width - 8) { x = 8; y += rowHeight + line.gap; rowHeight = 0; }
    if (y + box.height > height - 8) { element.remove(); break; }
    element.style.left = x + 'px';
    element.style.top = y + 'px';
    x += box.width + line.space;
    rowHeight = Math.max(rowHeight, box.height);
    placed.push([element, line.text]);
  }
  return placed.map(([element, text]) => {
    const range = document.createRange();
    range.selectNodeContents(element);
    const box = range.getBoundingClientRect();
    return [box.left, box.top, box.right, box.bottom, text];
  });
}
"""

os.makedirs(os.path.join(output, "images"), exist_ok=True)
labels = open(os.path.join(output, "labels.tsv"), "a", encoding="utf-8")
line_count = 0
with sync_playwright() as playwright:
    browser = playwright.chromium.launch(channel="chrome")
    context_by_scale = {
        scale: browser.new_context(
            viewport={"width": 1280, "height": 720}, device_scale_factor=scale
        )
        for scale in sorted(set(SCALES))
    }
    tab_by_scale = {scale: context.new_page() for scale, context in context_by_scale.items()}
    for tab in tab_by_scale.values():
        for style_sheet in STYLE_SHEET_BY_SCRIPT.values():
            tab.add_style_tag(content=style_sheet)
        tab.evaluate(
            "Promise.all([...document.fonts].map(font => font.load())).then(fonts => fonts.length)"
        )
    for page_index in range(page_count):
        scale = random.choice(SCALES)
        tab = tab_by_scale[scale]
        dark = random.random() < 0.4
        foreground, background = color(dark)
        tab.evaluate(f"document.documentElement.style.background = '{background}'")
        lines = []
        for _ in range(120):
            language, sentences = random.choice(languages) if languages else ("", [])
            line_text = text(sentences)
            if SHORT:
                line_words = line_text.split()
                start = random.randrange(max(1, len(line_words)))
                line_text = " ".join(line_words[start : start + random.randint(1, 3)])
            if ONE_CASE:
                line_text = line_text.upper() if random.random() < 0.5 else line_text.lower()
            if not line_text or not all(
                character in known for character in " ".join(line_text.split())
            ):
                continue
            line_foreground, line_background = (
                color(dark) if random.random() < 0.5 else (foreground, background)
            )
            size = random.choice(
                [10, 11, 11, 12, 12, 13, 13, 13, 14, 14, 15, 16, 16, 18, 20, 22, 24, 28, 32]
            )
            weight = random.choice([400, 400, 400, 400, 300, 600, 700])
            family = random.choice(script_fonts(line_text))
            lines.append(
                {
                    "text": line_text,
                    "language": language,
                    "foreground": line_foreground,
                    "background": line_background,
                    "chip": random.random() < 0.3,
                    "padding": f"{random.randint(1, 6)}px {random.randint(2, 12)}px",
                    "font": f"{'italic ' if random.random() < 0.08 else ''}"
                    f"{weight} {size}px '{family}'",
                    "spacing": random.choice(["0px"] * 9 + ["0.5px", "-0.3px", "1px"]),
                    "underline": random.random() < 0.05,
                    "gap": random.randint(2, 24),
                    "space": random.randint(10, 80),
                }
            )
        tab.evaluate(
            f"document.body.style.margin = '0'; document.body.style.background = '{background}'"
        )
        boxes = tab.evaluate(LAYOUT, lines)
        image = Image.open(io.BytesIO(tab.screenshot())).convert("RGB")
        for left, top, right, bottom, line_text in boxes:
            if right - left < 2 or bottom - top < 4:
                continue
            line_height = (bottom - top) * scale
            box = (
                left * scale - random.uniform(0, 0.6) * line_height,
                top * scale - random.uniform(-0.05, 0.25) * line_height,
                right * scale + random.uniform(0, 0.6) * line_height,
                bottom * scale + random.uniform(-0.05, 0.25) * line_height,
            )
            box = tuple(
                int(round(coordinate))
                for coordinate in (
                    max(0, box[0]),
                    max(0, box[1]),
                    min(image.width, box[2]),
                    min(image.height, box[3]),
                )
            )
            name = f"{seed}-{page_index}-{line_count}.png"
            image.crop(box).save(os.path.join(output, "images", name))
            labels.write(f"images/{name}\t{get_display(' '.join(line_text.split()))}\n")
            line_count += 1
        if page_index % 50 == 0:
            labels.flush()
            print(f"page {page_index}, {line_count} lines", flush=True)
    browser.close()
labels.close()
print("lines", line_count)
