"""Writes the lines of captures of websites by script, for the reader of each script. A capture
directory holds lines/<worker>/labels.tsv, with the path of the image and the text of each line, and
the images. The lines go to <output>/<script>-training/<capture>-<worker>/labels.tsv and
<output>/<script>-validation/..., with paths to the images of the capture directories.

split_lines.py <capture directories, comma separated> <output directory>

The validation lines of a script are all its lines of whole workers, until they are at least 1000.
The workers go from the last to the first, in the capture directories in sorted order. The sites of
a worker are in no other worker of its capture directory.
"""

import collections
import glob
import os
import sys

from text_script import SCRIPTS, script_index

captures, output = sys.argv[1].split(","), sys.argv[2]
rows_by_script_and_worker = collections.defaultdict(list)
for capture in captures:
    for worker in glob.glob(os.path.join(capture, "lines", "*")):
        for row in open(os.path.join(worker, "labels.tsv"), encoding="utf-8").read().split("\n"):
            if row:
                path, text = row.split("\t", 1)
                rows_by_script_and_worker[
                    (SCRIPTS[script_index(text)], capture, int(os.path.basename(worker)))
                ].append(f"../../../{capture}/lines/{os.path.basename(worker)}/{path}\t{text}\n")
for script in sorted({key[0] for key in rows_by_script_and_worker}):
    keys = sorted(
        (key for key in rows_by_script_and_worker if key[0] == script),
        key=lambda key: (key[1], -key[2]),
    )
    validation_line_count = 0
    for key in keys:
        split = "validation" if validation_line_count < 1000 else "training"
        if split == "validation":
            validation_line_count += len(rows_by_script_and_worker[key])
        directory = os.path.join(
            output, f"{script}-{split}", f"{os.path.basename(key[1])}-{key[2]}"
        )
        os.makedirs(directory, exist_ok=True)
        open(os.path.join(directory, "labels.tsv"), "w", encoding="utf-8", newline="\n").writelines(
            rows_by_script_and_worker[key]
        )
    print(
        script,
        sum(len(rows_by_script_and_worker[key]) for key in keys) - validation_line_count,
        "training,",
        validation_line_count,
        "validation",
    )
