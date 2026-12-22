"""Trains TinyReader, or FastReader with READER_MODEL set to fast, on the lines of the data
directories.

train_reader.py <data directories, comma separated> <output directory> <epochs> [checkpoint
[characters of the checkpoint]]

With READER_VALIDATION set to data directories, comma separated, 2000 lines of these directories
are the validation lines. Then no line of these directories trains. Otherwise 2000 lines of the data
are the validation lines.

READER_MARGINS is a file of margins, such as detector-margins.npy: the margins of boxes of the text
detection model around the ink of their line. They are fractions of the ink height: top, bottom,
left, right. With READER_MARGINS, each line is cropped at its ink grown by the margins of a random
box, as the reader gets lines from that model. The validation lines take the median margins.
READER_MARGINS_PERCENT is the percent of the training lines cropped that way, 1 by default.
READER_LEARNING_RATE is the peak learning rate, 3e-4 by default.

READER_TEACHER is a TinyReader checkpoint of the same characters. With it, the reader also
learns the class distribution of each output of the teacher. The loss adds their
Kullback-Leibler divergence with the weight READER_DISTILLATION, 1 by default.
"""

import glob
import math
import multiprocessing
import os
import random
import sys
import time

import numpy as np
import torch
import torch.nn.functional as F
from PIL import Image

from fast_reader import FastReader
from tiny_reader import (
    CLASS_COUNT,
    CLASS_INDEX_BY_CHARACTER,
    HEIGHT,
    SPACE,
    STEP,
    TinyReader,
    characters,
)

DEVICE = "cuda" if torch.cuda.is_available() else "mps"
MARGINS = (
    np.load(os.environ["READER_MARGINS"]) if os.environ.get("READER_MARGINS") else np.zeros((1, 4))
)
MARGINS_PERCENT = float(os.environ.get("READER_MARGINS_PERCENT", "1"))
LEARNING_RATE = float(os.environ.get("READER_LEARNING_RATE", "3e-4"))
MEDIAN_MARGINS = np.median(MARGINS, 0)
DISTILLATION = float(os.environ.get("READER_DISTILLATION", "1"))


def ink_box(path):
    """The box of the pixels that differ from the most common color of the line and of its border.
    It is the whole line when fewer than 2 rows have such pixels."""
    pixels = np.asarray(Image.open(path).convert("RGB")).astype(int) // 8
    codes = pixels[:, :, 0] << 10 | pixels[:, :, 1] << 5 | pixels[:, :, 2]
    border = np.concatenate([codes[0], codes[-1], codes[:, 0], codes[:, -1]])
    mask = np.ones(codes.shape, dtype=bool)
    for code in (np.bincount(codes.ravel()).argmax(), np.bincount(border).argmax()):
        color = np.array([code >> 10, code >> 5 & 31, code & 31])
        mask &= np.abs(pixels - color).max(-1) > 6
    rows, columns = np.nonzero(mask.any(1))[0], np.nonzero(mask.any(0))[0]
    if len(rows) < 2:
        return 0, 0, codes.shape[1], codes.shape[0]
    return columns[0], rows[0], columns[-1] + 1, rows[-1] + 1


def crop_box(box, margins, size):
    """The box grown by the margins, as fractions of its height, in the line of the size."""
    left, top, right, bottom = box
    height = bottom - top
    left, top = max(0, round(left - margins[2] * height)), max(0, round(top - margins[0] * height))
    return (
        left,
        top,
        max(left + 1, min(size[0], round(right + margins[3] * height))),
        max(top + 1, min(size[1], round(bottom + margins[1] * height))),
    )


def load(data, output):
    samples = []
    for labels in sorted(
        (
            path
            for directory in data.split(",")
            for path in glob.glob(os.path.join(directory, "*", "labels.tsv"))
        ),
        key=lambda path: path.replace(os.sep, "/"),
    ):
        directory = os.path.dirname(labels)
        for row in open(labels, encoding="utf-8"):
            path, text = row.rstrip("\n").split("\t", 1)
            if text and all(character in CLASS_INDEX_BY_CHARACTER for character in text):
                samples.append((os.path.join(directory, path), text))
    sizes_path = os.path.join(output, "sizes.npy")
    if os.path.exists(sizes_path) and len(np.load(sizes_path)) == len(samples):
        sizes = np.load(sizes_path)
    else:
        sizes = np.array([Image.open(path).size for path, _ in samples])
        np.save(sizes_path, sizes)
    boxes_path = os.path.join(output, "ink-boxes.npy")
    if not os.environ.get("READER_MARGINS"):
        boxes = np.concatenate([np.zeros_like(sizes), sizes], 1)
    elif os.path.exists(boxes_path) and len(np.load(boxes_path)) == len(samples):
        boxes = np.load(boxes_path)
    else:
        with multiprocessing.Pool(8) as pool:
            boxes = np.array(pool.map(ink_box, [path for path, _ in samples], chunksize=256))
        np.save(boxes_path, boxes)
    crops = np.array([crop_box(box, MEDIAN_MARGINS, size) for box, size in zip(boxes, sizes)])
    widths = np.maximum(
        STEP,
        np.ceil(HEIGHT * (crops[:, 2] - crops[:, 0]) / (crops[:, 3] - crops[:, 1])).astype(int),
    )
    return samples, widths, boxes


def batch_width(width):
    """The widths of the batches are multiples of 64: the GPU then sees few shapes."""
    return math.ceil(width / 64) * 64


def batches(indices, widths):
    line_indices_by_width = {}
    for i in sorted(indices, key=lambda i: widths[i]):
        line_indices_by_width.setdefault(batch_width(widths[i]), []).append(i)
    column_count = 128 * 448
    return [
        line_indices[start : start + max(1, column_count // width)]
        for width, line_indices in line_indices_by_width.items()
        for start in range(0, len(line_indices), max(1, column_count // width))
    ]


class BatchDataset(torch.utils.data.Dataset):
    def __init__(self, samples, widths, boxes, batches, training):
        self.samples, self.widths, self.boxes, self.batches, self.training = (
            samples,
            widths,
            boxes,
            batches,
            training,
        )

    def __len__(self):
        return len(self.batches)

    def __getitem__(self, index):
        batch = self.batches[index]
        width = batch_width(max(self.widths[i] for i in batch))
        pixels = torch.zeros(len(batch), 3, HEIGHT, width)
        line_widths = []
        for row, i in enumerate(batch):
            image = Image.open(self.samples[i][0]).convert("RGB")
            line_width = int(self.widths[i])
            if not self.training or random.random() < MARGINS_PERCENT:
                margins = (
                    MARGINS[random.randrange(len(MARGINS))] if self.training else MEDIAN_MARGINS
                )
                image = image.crop(crop_box(self.boxes[i], margins, image.size))
            else:
                line_width = min(width, max(STEP, math.ceil(HEIGHT * image.width / image.height)))
            image = np.asarray(image)[:, :, ::-1].copy()
            image = torch.from_numpy(image).permute(2, 0, 1).float()[None] / 255
            resized = F.interpolate(
                image, size=(HEIGHT, line_width), mode="bilinear", align_corners=False
            )
            pixels[row, :, :, :line_width] = (resized[0] - 0.5) / 0.5
            line_widths.append(line_width)
        targets = torch.cat(
            [
                torch.tensor(
                    [CLASS_INDEX_BY_CHARACTER[character] for character in self.samples[i][1]]
                )
                for i in batch
            ]
        )
        target_lengths = torch.tensor([len(self.samples[i][1]) for i in batch])
        input_lengths = torch.tensor([math.ceil(line_width / STEP) for line_width in line_widths])
        return pixels, targets, target_lengths, input_lengths, torch.tensor(batch)


def one_thread(worker):
    torch.set_num_threads(1)


def ctc_loss(ctc, logits, targets, input_lengths, target_lengths):
    """The CTC loss on the blank and the classes of the targets only. It is the same loss, for far
    less work when there are many classes. Other classes fill the count up to a multiple of 1024:
    the GPU then sees few shapes. The CTC backward of PyTorch gives the probabilities minus the
    occupancy. The probabilities cancel only over all the classes, so a term of value 0 removes
    them."""
    used = torch.zeros(CLASS_COUNT, dtype=torch.bool)
    used[0] = True
    used[targets] = True
    class_count = min(CLASS_COUNT, math.ceil(int(used.sum()) / 1024) * 1024)
    classes = torch.cat([used.nonzero().flatten(), (~used).nonzero().flatten()])[:class_count]
    column_by_class = torch.zeros(CLASS_COUNT, dtype=torch.long)
    column_by_class[classes] = torch.arange(len(classes))
    log_probabilities = logits.log_softmax(-1)[:, :, classes.to(DEVICE)]
    loss = ctc(
        log_probabilities.transpose(0, 1),
        column_by_class[targets].to(DEVICE),
        input_lengths,
        target_lengths,
    )
    mask = (torch.arange(log_probabilities.shape[1])[None, :] < input_lengths[:, None]).to(DEVICE)
    weights = (1 / (len(input_lengths) * target_lengths)).to(DEVICE)
    probabilities = log_probabilities.exp()
    return (
        loss
        - (
            weights[:, None, None] * mask[:, :, None] * (probabilities - probabilities.detach())
        ).sum()
    )


def decode(logits, length):
    text, previous = [], 0
    for index in logits[:length].argmax(-1).tolist():
        if index != 0 and index != previous:
            text.append(" " if index == SPACE else characters[index - 1])
        previous = index
    return "".join(text)


def edit_distance(text, other_text):
    previous = list(range(len(other_text) + 1))
    for i, character in enumerate(text, 1):
        current = [i]
        for j, other_character in enumerate(other_text, 1):
            current.append(
                min(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + (character != other_character),
                )
            )
        previous = current
    return previous[-1]


def evaluate(model, samples, widths, boxes, validation):
    loader = torch.utils.data.DataLoader(
        BatchDataset(samples, widths, boxes, batches(validation, widths), False),
        batch_size=None,
        num_workers=4,
        worker_init_fn=one_thread,
    )
    model.eval()
    right_line_count, character_error_count, character_count, line_count = 0, 0, 0, 0
    with torch.no_grad():
        for pixels, _, _, input_lengths, batch in loader:
            logits = model(pixels.to(DEVICE)).cpu()
            for row, i in enumerate(batch.tolist()):
                text, truth = decode(logits[row], input_lengths[row]), samples[i][1]
                right_line_count += text == truth
                character_error_count += edit_distance(text, truth)
                character_count += len(truth)
                line_count += 1
    model.train()
    return right_line_count / line_count, character_error_count / character_count


def main():
    data, output, epochs = sys.argv[1], sys.argv[2], int(sys.argv[3])
    os.makedirs(output, exist_ok=True)
    random.seed(0)
    torch.manual_seed(0)
    validation_directories = os.environ.get("READER_VALIDATION")
    samples, widths, boxes = load(
        data + ("," + validation_directories if validation_directories else ""), output
    )
    keep = [
        i
        for i in range(len(samples))
        if widths[i] <= 1600 and len(samples[i][1]) * 1.2 <= widths[i] / STEP
    ]
    random.shuffle(keep)
    if validation_directories:
        validation_prefixes = tuple(
            os.path.join(directory, "") for directory in validation_directories.split(",")
        )
        validation = [i for i in keep if samples[i][0].startswith(validation_prefixes)][:2000]
        training = [i for i in keep if not samples[i][0].startswith(validation_prefixes)]
    else:
        validation, training = keep[:2000], keep[2000:]
    print(
        f"{len(samples)} lines, {len(training)} for training, {len(validation)} for validation",
        flush=True,
    )
    model = (FastReader() if os.environ.get("READER_MODEL") == "fast" else TinyReader()).to(DEVICE)
    teacher = None
    if os.environ.get("READER_TEACHER"):
        teacher = TinyReader().to(DEVICE).eval()
        teacher.load_state_dict(torch.load(os.environ["READER_TEACHER"], map_location="cpu"))
        for parameter in teacher.parameters():
            parameter.requires_grad_(False)
    if len(sys.argv) > 5:
        model.start_from(sys.argv[4], open(sys.argv[5], encoding="utf-8").read().splitlines())
    elif len(sys.argv) > 4:
        model.load_state_dict(torch.load(sys.argv[4], map_location="cpu"))
    accuracy, character_error_rate = evaluate(model, samples, widths, boxes, validation)
    print(
        f"before: line accuracy {accuracy:.4f}, character error rate {character_error_rate:.4f}",
        flush=True,
    )
    training_batches = batches(training, widths)
    optimizer = torch.optim.AdamW(model.parameters(), lr=LEARNING_RATE, weight_decay=1e-4)
    step_count = epochs * len(training_batches)
    scheduler = torch.optim.lr_scheduler.OneCycleLR(
        optimizer, max_lr=LEARNING_RATE, total_steps=step_count, pct_start=0.05
    )
    ctc = torch.nn.CTCLoss(blank=0, zero_infinity=True)
    step = 0
    for epoch in range(epochs):
        random.shuffle(training_batches)
        loader = torch.utils.data.DataLoader(
            BatchDataset(samples, widths, boxes, training_batches, True),
            batch_size=None,
            num_workers=8,
            worker_init_fn=one_thread,
            prefetch_factor=4,
        )
        start, losses = time.time(), []
        for pixels, targets, target_lengths, input_lengths, _ in loader:
            pixels = pixels.to(DEVICE)
            logits = model(pixels).float()
            loss = ctc_loss(ctc, logits, targets, input_lengths, target_lengths)
            if teacher is not None:
                with torch.no_grad():
                    distribution = teacher(pixels).float().softmax(-1)
                valid_steps = (torch.arange(logits.shape[1])[None, :] < input_lengths[:, None]).to(
                    DEVICE
                )
                divergence = F.kl_div(logits.log_softmax(-1), distribution, reduction="none").sum(
                    -1
                )
                loss = loss + DISTILLATION * (divergence * valid_steps).sum() / valid_steps.sum()
            optimizer.zero_grad()
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 5)
            optimizer.step()
            scheduler.step()
            losses.append(loss.item())
            step += 1
            if step % 200 == 0:
                print(
                    f"epoch {epoch} step {step}/{step_count} loss {np.mean(losses[-200:]):.4f} "
                    f"{time.time() - start:.0f} s",
                    flush=True,
                )
        torch.save(model.state_dict(), os.path.join(output, f"reader-{epoch}.pt"))
        accuracy, character_error_rate = evaluate(model, samples, widths, boxes, validation)
        print(
            f"epoch {epoch}: line accuracy {accuracy:.4f}, character error rate "
            f"{character_error_rate:.4f}",
            flush=True,
        )


if __name__ == "__main__":
    main()
