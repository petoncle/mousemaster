"""Trains the context model, which tells I, l and 1 apart from the characters around them.

train_context.py <output file> <source directories, comma separated> <capture directories, comma
separated>

The text is the sentences of text/*.txt in the languages of LANGUAGES, the lines of the .java and
.py files of the source directories, and the lines of the captures of websites.

The model is a logistic regression. Its features are the strings of up to MAX_NEIGHBORS characters
around the character, with up to MAX_LEFT on its left and MAX_RIGHT on its right. The hash of a
string gives its row in the output file. A row holds one signed byte for each character of
CHARACTERS: its score in units of SCORE_UNIT. Í counts as I, and ĺ as l. The engine adds the scores
of the strings to the logit that the reader gives to the character. WEIGHT makes the scores smaller,
because the reader also learns from the characters around a character.
"""

import glob
import os
import random
import sys

import numpy as np
import torch
import torch.nn.functional as F

CHARACTERS = "Il1"
MAX_LEFT, MAX_RIGHT, MAX_NEIGHBORS = 4, 4, 6
HASH_BITS = 19
SCORE_UNIT = 1 / 32
WEIGHT = 0.7
LANGUAGES = (
    "afr bos cat ces cym dan deu eng est eus fin fra gle glg hrv hun ind isl ita lit lvs mlt nld "
    "nno nob pol por ron slk slv spa sqi swe tur vie zsm"
).split()
# Each other language has the share 1.
SHARES = {"eng": 4, "java": 10, "py": 10, "captures": 10}
EPOCHS, BATCH_SIZE, LEARNING_RATE, PENALTY = 12, 16384, 0.05, 2e-8

DEVICE = "cuda" if torch.cuda.is_available() else "mps"


def language_lines(language):
    sentences = []
    for path in sorted(glob.glob(f"text/{language}.txt") + glob.glob(f"text/{language}_*.txt")):
        with open(path, encoding="utf-8") as file:
            sentences += file.read().split("\n")[:-1]
    return sentences


def displayed(line, source):
    """The line, or some of its words, as a title, a menu or a button shows them. Turkish has other
    capitals."""
    kind = random.random()
    if source != "tur" and kind < 0.05:
        line = line.upper()
    elif source != "tur" and kind < 0.2:
        line = " ".join(word[:1].upper() + word[1:] for word in line.split(" "))
    words = line.split(" ")
    if random.random() < 0.5:
        start = random.randrange(len(words))
        words = words[start : start + random.randint(1, 4)]
    return " ".join(words)


def source_lines(extension):
    lines = set()
    for directory in sys.argv[2].split(","):
        for path in sorted(
            glob.glob(os.path.join(directory, "**", "*." + extension), recursive=True)
        ):
            with open(path, encoding="utf-8", errors="ignore") as file:
                lines.update(" ".join(line.split()) for line in file)
    return sorted(lines)


def captured_lines():
    lines = set()
    for directory in sys.argv[3].split(","):
        for path in sorted(glob.glob(os.path.join(directory, "lines", "*", "labels.tsv"))):
            with open(path, encoding="utf-8") as file:
                lines.update(row.rstrip("\n").split("\t", 1)[1] for row in file)
    return sorted(lines)


def context_code(character):
    """I and l are one character around another one, as are the digits."""
    if character in "IlÍĺ":
        return ord("l")
    if character.isdecimal():
        return ord("0")
    return ord(" ") if character.isspace() else ord(character) & 0xFFFF


def examples(lines):
    """The codes around each character of CHARACTERS, with 0 for the character itself, and its index
    in CHARACTERS."""
    neighbors, classes = [], []
    for line in lines:
        padded_line = " " * MAX_LEFT + line + " " * MAX_RIGHT
        codes = [context_code(character) for character in padded_line]
        for index, character in enumerate(line.replace("Í", "I").replace("ĺ", "l")):
            if character in CHARACTERS:
                neighbors.append(codes[index : index + MAX_LEFT + 1 + MAX_RIGHT])
                classes.append(CHARACTERS.index(character))
    neighbors = np.array(neighbors, np.uint32)
    neighbors[:, MAX_LEFT] = 0
    return neighbors, np.array(classes)


def rows(neighbors):
    """The rows of the strings of each example. The hash of a string is the one of
    String.hashCode() in Java."""
    columns = []
    for left in range(MAX_LEFT + 1):
        hashes = np.zeros(len(neighbors), np.uint32)
        for column in range(MAX_LEFT - left, MAX_LEFT + 1):
            hashes = hashes * np.uint32(31) + neighbors[:, column]
        for right in range(min(MAX_RIGHT, MAX_NEIGHBORS - left) + 1):
            if right > 0:
                hashes = hashes * np.uint32(31) + neighbors[:, MAX_LEFT + right]
            columns.append(hashes * np.uint32(0x9E3779B1) >> np.uint32(32 - HASH_BITS))
    return np.stack(columns, 1).astype(np.int32)


def main():
    random.seed(1)
    torch.manual_seed(1)
    training, held_out = [], []
    sources = [(language, language_lines(language)) for language in LANGUAGES]
    sources += [(extension, source_lines(extension)) for extension in ("java", "py")]
    sources.append(("captures", captured_lines()))
    for source, plain_lines in sources:
        lines = [displayed(line, source) for line in plain_lines]
        random.shuffle(lines)
        held_out_count = len(lines) // 33
        for split, split_lines in (
            (held_out, lines[:held_out_count]),
            (training, lines[held_out_count:]),
        ):
            neighbors, classes = examples(split_lines)
            weights = np.full(len(classes), SHARES.get(source, 1) / len(classes), np.float32)
            split.append((rows(neighbors), classes, weights))
        print(source, len(lines), end=" ", flush=True)
    training_rows, training_classes, training_weights = map(
        torch.from_numpy, map(np.concatenate, zip(*training))
    )
    training_weights /= training_weights.mean()
    print(f"\n{len(training_classes)} examples")
    scores = torch.nn.Embedding(1 << HASH_BITS, len(CHARACTERS)).to(DEVICE)
    torch.nn.init.zeros_(scores.weight)
    optimizer = torch.optim.Adam(scores.parameters(), lr=LEARNING_RATE)
    batch_count = len(training_classes) // BATCH_SIZE
    scheduler = torch.optim.lr_scheduler.OneCycleLR(
        optimizer, LEARNING_RATE, total_steps=EPOCHS * batch_count, pct_start=0.1
    )
    for _ in range(EPOCHS):
        order = torch.randperm(len(training_classes))
        for batch in order[: batch_count * BATCH_SIZE].split(BATCH_SIZE):
            losses = F.cross_entropy(
                scores(training_rows[batch].to(DEVICE)).sum(1),
                training_classes[batch].to(DEVICE),
                reduction="none",
            )
            loss = (losses * training_weights[batch].to(DEVICE)).mean()
            loss = loss + PENALTY * scores.weight.pow(2).sum()
            optimizer.zero_grad()
            loss.backward()
            optimizer.step()
            scheduler.step()
    units = (scores.weight.detach().cpu() * WEIGHT / SCORE_UNIT).round().clamp(-128, 127)
    units.numpy().astype(np.int8).tofile(sys.argv[1])
    held_out_rows, held_out_classes, _ = map(torch.from_numpy, map(np.concatenate, zip(*held_out)))
    chosen = torch.cat(
        [units[batch.long()].sum(1).argmax(1) for batch in held_out_rows.split(BATCH_SIZE)]
    )
    for index, character in enumerate(CHARACTERS):
        right = (chosen == held_out_classes)[held_out_classes == index].float().mean()
        print(f"held-out {character}: {right:.4f} right")


if __name__ == "__main__":
    main()
