"""Drops the lines without ink, which the labels of the page count as visible but which are not
drawn. Such a line is under an overlay that the hit test does not see, such as one in a closed
shadow root. A line has ink when at least 3% of its pixels are more than 40 from their median
brightness, as in CaptureCorpus.inked. The brightness of a pixel is the mean of its channels.

filter_ink.py <split directory> <pages directories, comma separated>

The first run keeps the input files as labels-all.tsv, <n>-all.tsv and <n>-ignore-all.tsv, and
each run reads them. labels.tsv of the split directory and <n>.tsv of the pages keep the lines with
ink. <n>-ignore.tsv keeps the boxes of <n>-ignore-all.tsv and the boxes of the lines without ink.
"""

import glob
import os
import shutil
import sys
from multiprocessing import Pool

import numpy as np
from PIL import Image


def inked(image):
    brightness = np.asarray(image.convert("RGB"), np.int16).sum(-1) // 3
    return brightness.size > 0 and (np.abs(brightness - np.median(brightness)) > 40).mean() >= 0.03


def filter_labels(labels_path):
    directory = os.path.dirname(labels_path)
    all_labels_path = os.path.join(directory, "labels-all.tsv")
    if not os.path.exists(all_labels_path):
        shutil.copy(labels_path, all_labels_path)
    rows = [row for row in open(all_labels_path, encoding="utf-8").read().split("\n") if row]
    kept = [
        row for row in rows if inked(Image.open(os.path.join(directory, row.split("\t", 1)[0])))
    ]
    open(labels_path, "w", encoding="utf-8", newline="\n").writelines(row + "\n" for row in kept)
    return len(rows), len(kept)


def filter_page(lines_path):
    all_lines_path = lines_path[:-4] + "-all.tsv"
    if not os.path.exists(all_lines_path):
        shutil.copy(lines_path, all_lines_path)
    rows = [row for row in open(all_lines_path, encoding="utf-8").read().split("\n") if row]
    image = Image.open(lines_path[:-4] + ".png")
    kept, dropped = [], []
    for row in rows:
        left, top, right, bottom = (int(value) for value in row.split("\t")[:4])
        (kept if inked(image.crop((left, top, right, bottom))) else dropped).append(row)
    open(lines_path, "w", encoding="utf-8", newline="\n").writelines(row + "\n" for row in kept)
    ignore_path, all_ignore_path = (
        lines_path[:-4] + "-ignore.tsv",
        lines_path[:-4] + "-ignore-all.tsv",
    )
    if not os.path.exists(all_ignore_path):
        open(all_ignore_path, "a", encoding="utf-8").close()
        if os.path.exists(ignore_path):
            shutil.copy(ignore_path, all_ignore_path)
    ignored = [row for row in open(all_ignore_path, encoding="utf-8").read().split("\n") if row]
    open(ignore_path, "w", encoding="utf-8", newline="\n").writelines(
        row + "\n" for row in ignored + ["\t".join(row.split("\t")[:4]) for row in dropped]
    )
    return len(rows), len(kept)


if __name__ == "__main__":
    split_directory, pages_directories = sys.argv[1], sys.argv[2].split(",")
    with Pool(8) as pool:
        for name in sorted(os.listdir(split_directory)):
            counts = pool.map(
                filter_labels, glob.glob(os.path.join(split_directory, name, "*", "labels.tsv"))
            )
            print(
                f"{name}: {sum(kept_count for _, kept_count in counts)} of "
                f"{sum(row_count for row_count, _ in counts)} lines have ink",
                flush=True,
            )
        lines_paths = [
            path
            for directory in pages_directories
            for path in glob.glob(os.path.join(directory, "*", "*.tsv"))
            if not path.endswith(("-ignore.tsv", "-all.tsv"))
        ]
        counts = pool.map(filter_page, lines_paths)
        print(
            f"pages: {sum(kept_count for _, kept_count in counts)} of "
            f"{sum(row_count for row_count, _ in counts)} lines have ink"
        )
