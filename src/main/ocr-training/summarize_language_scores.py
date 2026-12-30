"""Words right and character error rate per language, over every page of the language.

Usage: summarize_language_scores.py <name>=<RecognizeCorpus output>...

The pages of a language have the same text: in the fonts of the language, and in each typeface
(a page name that ends with -noto, -roboto or -open-sans).
"""

import collections
import re
import sys

languages = [
    "en",
    "fr",
    "it",
    "de",
    "es",
    "pt-BR",
    "vi",
    "tr",
    "id",
    "cs",
    "da",
    "nl",
    "nb",
    "nn",
    "ms",
    "pl",
    "ro",
    "sv",
    "ru",
    "uk",
    "zh-Hans",
    "zh-Hant",
    "yue-Hans",
    "yue-Hant",
    "ja",
    "ko",
    "ar",
    "ars",
    "th",
    "hu",
    "fi",
    "et",
    "lv",
    "lt",
    "sk",
    "sl",
    "hr",
    "bs",
    "sr",
    "ca",
    "gl",
    "eu",
    "is",
    "ga",
    "cy",
    "mt",
    "sq",
    "af",
    "bg",
    "mk",
    "be",
    "el",
    "he",
    "fa",
    "ur",
]
scores_by_language_by_output = {}
for argument in sys.argv[1:]:
    output, path = argument.split("=", 1)
    scores_by_language = collections.defaultdict(list)
    for line in open(path, encoding="utf-8"):
        match = re.match(
            r"language-(.+?)-(light|dark)-\d+(?:-[a-z-]+)?\s+(\d+)\s+[\d.]+%"
            r"\s+(\d+)\s+(\d+)\s+\d+\s+(\d+)\s+(\d+)",
            line,
        )
        if match:
            word_count, missed_word_count, wrong_word_count = (
                int(match.group(3)),
                int(match.group(4)),
                int(match.group(5)),
            )
            scores_by_language[match.group(1)].append(
                dict(
                    word_count=word_count,
                    right_word_count=word_count - missed_word_count - wrong_word_count,
                    code_point_count=int(match.group(6)),
                    code_point_error_count=int(match.group(7)),
                )
            )
    scores_by_language_by_output[output] = scores_by_language
outputs = list(scores_by_language_by_output)
print(
    f"{'language':10}"
    + "".join(f"{output + ' right':>16}{output + ' CER':>14}" for output in outputs)
)
rates_by_output = collections.defaultdict(list)
for language in languages:
    row = f"{language:10}"
    for output in outputs:
        scores = scores_by_language_by_output[output].get(language, [])
        if not scores:
            row += f"{'-':>16}{'-':>14}"
            continue
        right_rate = 100 * sum(score["right_word_count"] for score in scores) / sum(
            score["word_count"] for score in scores
        )
        error_rate = 100 * sum(score["code_point_error_count"] for score in scores) / sum(
            score["code_point_count"] for score in scores
        )
        rates_by_output[output].append((right_rate, error_rate))
        row += f"{right_rate:>15.1f}%{error_rate:>13.1f}%"
    print(row)
row = f"{'average':10}"
for output in outputs:
    rates = rates_by_output[output]
    right_rate = sum(right_rate for right_rate, _ in rates) / len(rates)
    error_rate = sum(error_rate for _, error_rate in rates) / len(rates)
    row += f"{right_rate:>15.1f}%{error_rate:>13.1f}%"
print(row)
