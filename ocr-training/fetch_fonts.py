"""Writes the Google Fonts of the families in weights 300 to 700, as one style sheet with the font
files inline, for generate_lines.py.

fetch_fonts.py <output.css> <families, comma separated>
"""

import base64
import re
import sys
import urllib.error
import urllib.request

AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/130.0 Safari/537.36"
)

opener = urllib.request.build_opener()
opener.addheaders = [("User-Agent", AGENT)]
rules = []
for family in sys.argv[2].split(","):
    weight_count = 0
    for weight in (300, 400, 500, 600, 700):
        try:
            css = (
                opener.open(
                    f"https://fonts.googleapis.com/css2?family={family.replace(' ', '+')}"
                    f":wght@{weight}",
                    timeout=60,
                )
                .read()
                .decode()
            )
        except urllib.error.HTTPError:
            continue
        for url in set(re.findall(r"url\((https://fonts\.gstatic\.com/[^)]+)\)", css)):
            font = base64.b64encode(opener.open(url, timeout=60).read()).decode()
            css = css.replace(url, "data:font/woff2;base64," + font)
        rules.append(css)
        weight_count += 1
    print(family, weight_count, "weights", flush=True)
open(sys.argv[1], "w", encoding="utf-8").write("\n".join(rules))
