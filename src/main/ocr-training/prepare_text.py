"""Writes text/<code>.txt for each code: the sentences of text/<code>_sentences.tsv.bz2 with only
the characters of the characters file. It leaves out a sentence that holds a sentence of the test
pages. It keeps 300,000 sentences at most, in a random order.

prepare_text.py <src/test/resources/vision, the directory of the language-*.html test pages>
<characters file> <code>...

TEXT_EVALUATION_PAGES is a list of directories, comma separated, of the pages of another
evaluation. Each <page>.json of these directories is a list of words, with their text t and their
box x, y, w, h. A sentence that holds a line of three words or more of these pages is left out too.
"""

import bz2
import collections
import glob
import html
import json
import os
import random
import re
import sys
import unicodedata

random.seed(1)
known = set(open(sys.argv[2], encoding="utf-8").read().splitlines()) | {" "}
test_sentences = set()
for path in glob.glob(sys.argv[1] + "/language-*.html"):
    for text in re.findall(r">([^<>]{15,})<", open(path, encoding="utf-8").read()):
        for sentence in re.split(r"(?<=[.!?。？！])\s*", html.unescape(text)):
            if len(sentence) >= 8:
                test_sentences.add(unicodedata.normalize("NFC", sentence).casefold())
print(len(test_sentences), "test sentences")


def page_lines(path):
    """The lines of a page of words, each from the left. A word goes to the first line whose first
    word has its top less than half the smaller height of the two away."""
    lines = []
    for word in sorted(json.load(open(path, encoding="utf-8")), key=lambda word: word["y"]):
        line = next(
            (
                line
                for line in lines
                if abs(line[0]["y"] - word["y"]) * 2 < min(line[0]["h"], word["h"])
            ),
            None,
        )
        if line is None:
            lines.append([word])
        else:
            line.append(word)
    return [
        " ".join(word["t"] for word in sorted(line, key=lambda word: word["x"])) for line in lines
    ]


evaluation_lines_by_first_words = collections.defaultdict(set)
for directory in filter(None, os.environ.get("TEXT_EVALUATION_PAGES", "").split(",")):
    for path in glob.glob(os.path.join(directory, "*.json")):
        for line in page_lines(path):
            words = unicodedata.normalize("NFC", line).casefold().split()
            if len(words) >= 3:
                evaluation_lines_by_first_words[" ".join(words[:3])].add(" ".join(words))
print(sum(len(lines) for lines in evaluation_lines_by_first_words.values()), "evaluation lines")


def has_evaluation_line(folded):
    words = folded.split()
    return any(
        line in folded
        for start in range(len(words) - 2)
        for line in evaluation_lines_by_first_words.get(" ".join(words[start : start + 3]), ())
    )


for code in sys.argv[3:]:
    sentences = set()
    with bz2.open(f"text/{code}_sentences.tsv.bz2", "rt", encoding="utf-8") as file:
        for line in file:
            fields = line.rstrip("\n").split("\t")
            if len(fields) < 3:
                continue
            sentence = " ".join(unicodedata.normalize("NFC", fields[2]).split())
            folded = sentence.casefold()
            if (
                sentence
                and all(character in known for character in sentence)
                and not any(test_sentence in folded for test_sentence in test_sentences)
                and not has_evaluation_line(folded)
            ):
                sentences.add(sentence)
    sentences = sorted(sentences)
    random.shuffle(sentences)
    sentences = sentences[:300000]
    open(f"text/{code}.txt", "w", encoding="utf-8", newline="\n").write(
        "".join(sentence + "\n" for sentence in sentences)
    )
    print(code, len(sentences))
