"""Words right, words missed and character error rate of the held-out or development screens.

Usage: summarize_screen_scores.py <name>=<RecognizeCorpus output>...

The rates are per language, platform, source (web, app) and screen scale, over the screens that
every output has. The script prints totals only: nobody reads the held-out screens word by word.
"""

import re
import sys

pattern = re.compile(
    r"((?:heldout|development)-(macos|windows)-(web|app)-(.+)-([^-]+)-(\d)x-(\d+))"
    r"\s+(\d+)\s+[\d.]+%\s+(\d+)\s+(\d+)\s+\d+\s+(\d+)\s+(\d+)\s+[\d.]+%\s*(\d*)"
)
score_by_screen_by_output = {}
for argument in sys.argv[1:]:
    output, path = argument.split("=", 1)
    score_by_screen = {}
    for line in open(path, encoding="utf-8"):
        match = pattern.match(line)
        if match:
            word_count = int(match.group(8))
            missed_word_count, wrong_word_count = int(match.group(9)), int(match.group(10))
            score_by_screen[match.group(1)] = dict(
                platform=match.group(2),
                source=match.group(3),
                language=match.group(4),
                scale=match.group(6) + "x",
                word_count=word_count,
                right_word_count=word_count - missed_word_count - wrong_word_count,
                missed_word_count=missed_word_count,
                code_point_count=int(match.group(11)),
                code_point_error_count=int(match.group(12)),
                fastest_run_milliseconds=int(match.group(13)) if match.group(13) else None,
            )
    score_by_screen_by_output[output] = score_by_screen
common_screens = set.intersection(*(set(scores) for scores in score_by_screen_by_output.values()))
outputs = list(score_by_screen_by_output)
first_scores = score_by_screen_by_output[outputs[0]]


def table(title, group_of):
    groups = sorted({group_of(first_scores[screen]) for screen in common_screens})
    print(
        f"\n{title:12}{'words':>8}"
        + "".join(
            f"{output + ' right':>16}{output + ' missed':>14}{output + ' CER':>10}"
            for output in outputs
        )
    )
    for group in groups + ["total"]:
        screens = [
            screen
            for screen in common_screens
            if group == "total" or group_of(first_scores[screen]) == group
        ]
        word_count = sum(first_scores[screen]["word_count"] for screen in screens)
        row = f"{group:12}{word_count:>8}"
        for output in outputs:
            scores = [score_by_screen_by_output[output][screen] for screen in screens]
            right_word_count = sum(score["right_word_count"] for score in scores)
            missed_word_count = sum(score["missed_word_count"] for score in scores)
            error_count = sum(score["code_point_error_count"] for score in scores)
            code_point_count = sum(score["code_point_count"] for score in scores)
            row += (
                f"{100 * right_word_count / word_count:>15.1f}%"
                f"{100 * missed_word_count / word_count:>13.1f}%"
                f"{100 * error_count / code_point_count:>9.1f}%"
            )
        print(row)


print(f"screens {len(common_screens)}")
table("language", lambda score: score["language"])
table("platform", lambda score: score["platform"])
table("source", lambda score: score["source"])
table("scale", lambda score: score["scale"])
for output in outputs:
    run_milliseconds = sorted(
        score_by_screen_by_output[output][screen]["fastest_run_milliseconds"]
        for screen in common_screens
        if score_by_screen_by_output[output][screen]["fastest_run_milliseconds"] is not None
    )
    if run_milliseconds:
        print(
            f"\n{output}: median {run_milliseconds[len(run_milliseconds) // 2]} ms, "
            f"90th percentile {run_milliseconds[int(len(run_milliseconds) * 0.9)]} ms"
        )
