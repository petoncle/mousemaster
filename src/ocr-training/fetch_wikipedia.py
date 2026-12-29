"""Writes text/<code>_wikipedia_sentences.tsv.bz2: the lines of the introductions of random articles
of a Wikipedia, in the export format of Tatoeba. prepare_text.py reads it.

fetch_wikipedia.py <wikipedia language> <code> <request count>
"""

import bz2
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

wikipedia, code, request_count = sys.argv[1], sys.argv[2], int(sys.argv[3])
lines = set()
request_index = 0
while request_index < request_count:
    query = urllib.parse.urlencode(
        {
            "action": "query",
            "generator": "random",
            "grnnamespace": 0,
            "grnlimit": 20,
            "prop": "extracts",
            "exintro": 1,
            "explaintext": 1,
            "exlimit": 20,
            "format": "json",
        }
    )
    url = f"https://{wikipedia}.wikipedia.org/w/api.php?{query}"
    try:
        with urllib.request.urlopen(
            urllib.request.Request(url, headers={"User-Agent": "ocr-training/1.0"}), timeout=60
        ) as response:
            pages = json.load(response).get("query", {}).get("pages", {})
    except urllib.error.HTTPError as error:
        print("HTTP", error.code, flush=True)
        time.sleep(30)
        continue
    for page in pages.values():
        for line in page.get("extract", "").split("\n"):
            line = " ".join(line.split())
            if 4 <= len(line) and not line.startswith("="):
                lines.add(line)
    request_index += 1
    print(request_index, len(lines), flush=True)
    time.sleep(5)
with bz2.open(
    f"text/{code}_wikipedia_sentences.tsv.bz2", "wt", encoding="utf-8", newline="\n"
) as file:
    for number, line in enumerate(sorted(lines)):
        file.write(f"{number}\t{code}\t{line}\n")
