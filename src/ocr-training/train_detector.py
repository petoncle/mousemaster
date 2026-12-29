"""Fine-tunes the text detection model on the pages of captures of websites. A page is
pages/<worker>/<n>.png, with <n>.tsv and <n>-ignore.tsv. <n>.tsv holds the left, top, right, bottom
and text of each line. <n>-ignore.tsv holds the boxes of images, frames, fields and hidden text.

train_detector.py <pages directories, comma separated> <detection model.onnx> <output directory>
<epochs> <sides, comma separated>

Each page is scaled for a side picked from the sides, as OnnxTextRecognizer scales a screen for the
model. The label of a line is its box shrunk by the growth of OnnxTextRecognizer. The label is at
least MINIMUM_SIDE pixels each way, which OnnxTextRecognizer keeps: the model then finds the lines
that the engine reads. The learning rate is DETECTOR_LEARNING_RATE, 3e-5 by default.

The teacher is the model before the training. In the boxes of the ignore files and of the lines
under MINIMUM_SIDE, the target is the map of the teacher instead of the label. The weight of that
loss is DETECTOR_DISTILLATION, 1 by default, and 0 leaves these boxes out of the loss.

The pages of the other workers train. The first 150 pages of the last workers of the directories
are for validation: their sites are not in the other workers.
"""

import glob
import math
import os
import random
import sys
import time

import numpy as np
import scipy.ndimage
import torch
import torch.nn.functional as F
from PIL import Image

from onnx_torch import OnnxModule

DEVICE = "cuda" if torch.cuda.is_available() else "mps"
MEANS = torch.tensor([0.485, 0.456, 0.406]).view(3, 1, 1)
DEVIATIONS = torch.tensor([0.229, 0.224, 0.225]).view(3, 1, 1)
UNCLIP_RATIO, TEXT_THRESHOLD, LINE_THRESHOLD = 1.4, 0.2, 0.4
CROP = 640
DISTILLATION = float(os.environ.get("DETECTOR_DISTILLATION", "1"))
# OnnxTextRecognizer drops the areas under 5 pixels high or wide.
MINIMUM_SIDE = 5
LEARNING_RATE = float(os.environ.get("DETECTOR_LEARNING_RATE", "3e-5"))


def boxes(path):
    if not os.path.exists(path):
        return np.zeros((0, 4), np.float32)
    rows = [
        line.split("\t")[:4] for line in open(path, encoding="utf-8").read().split("\n") if line
    ]
    return np.array(rows, np.float32).reshape(-1, 4)


def growth_margin(width, height):
    """The margin that OnnxTextRecognizer adds on each side of a found area of width and height."""
    return width * height * UNCLIP_RATIO / (2 * (width + height))


def shrink_margin(width, height):
    """The margin g such that the area shrunk by g on each side grows back by g. With r the unclip
    ratio, g is the smaller root of (8 + 4r)g^2 - 2(1 + r)(width + height)g + r width height."""
    quadratic_coefficient = 8 + 4 * UNCLIP_RATIO
    half_linear_coefficient = -(1 + UNCLIP_RATIO) * (width + height)
    constant = UNCLIP_RATIO * width * height
    return (
        -half_linear_coefficient
        - math.sqrt(half_linear_coefficient**2 - quadratic_coefficient * constant)
    ) / quadratic_coefficient


def map_size(width, height, side):
    ratio = min(1, side / max(width, height))
    return max(32, round(int(width * ratio) / 32) * 32), max(
        32, round(int(height * ratio) / 32) * 32
    )


def sample(page, side):
    """The input of the model for the page, with the label and the mask of the loss, at the size of
    the map."""
    image = torch.from_numpy(
        np.asarray(Image.open(page).convert("RGB"))[:, :, ::-1].copy()
    ).permute(2, 0, 1)
    height, width = image.shape[1:]
    map_width, map_height = map_size(width, height, side)
    pixels = F.interpolate(
        image[None].float() / 255,
        size=(map_height, map_width),
        mode="bilinear",
        align_corners=False,
    )[0]
    pixels = (pixels - MEANS) / DEVIATIONS
    scale = np.array([map_width / width, map_height / height] * 2, np.float32)
    label = np.zeros((map_height, map_width), np.float32)
    mask = np.ones((map_height, map_width), np.float32)
    lines = boxes(page[:-4] + ".tsv") * scale
    for left, top, right, bottom in lines:
        if bottom - top < MINIMUM_SIDE:
            mask[max(0, round(top)) : round(bottom) + 1, max(0, round(left)) : round(right) + 1] = 0
            continue
        margin = shrink_margin(right - left, bottom - top)
        x, y = (left + right) / 2, (top + bottom) / 2
        half_width = max((right - left) / 2 - margin, MINIMUM_SIDE / 2)
        half_height = max((bottom - top) / 2 - margin, MINIMUM_SIDE / 2)
        label[
            max(0, round(y - half_height)) : round(y + half_height),
            max(0, round(x - half_width)) : round(x + half_width),
        ] = 1
    for left, top, right, bottom in boxes(page[:-4] + "-ignore.tsv") * scale:
        mask[
            max(0, math.floor(top)) : math.ceil(bottom), max(0, math.floor(left)) : math.ceil(right)
        ] = 0
    return pixels, torch.from_numpy(label), torch.from_numpy(mask), lines


def crop(pixels, label, mask):
    height, width = label.shape
    top, left = random.randint(0, max(0, height - CROP)), random.randint(0, max(0, width - CROP))
    pixel_crop, label_crop, mask_crop = (
        torch.zeros(3, CROP, CROP),
        torch.zeros(CROP, CROP),
        torch.zeros(CROP, CROP),
    )
    row_count, column_count = min(CROP, height), min(CROP, width)
    pixel_crop[:, :row_count, :column_count] = pixels[
        :, top : top + row_count, left : left + column_count
    ]
    label_crop[:row_count, :column_count] = label[top : top + row_count, left : left + column_count]
    mask_crop[:row_count, :column_count] = mask[top : top + row_count, left : left + column_count]
    return pixel_crop, label_crop, mask_crop


class CropDataset(torch.utils.data.Dataset):
    def __init__(self, pages, sides):
        self.pages, self.sides = pages, sides

    def __len__(self):
        return len(self.pages)

    def __getitem__(self, index):
        pixels, label, mask, _ = sample(self.pages[index], random.choice(self.sides))
        return crop(pixels, label, mask)


def loss(probabilities, label, mask):
    """The loss of DB on its probability map: five times the binary cross entropy, plus the dice
    loss. The cross entropy takes the positives and the hardest negatives, three for one positive.
    """
    entropy = F.binary_cross_entropy(probabilities.clamp(1e-6, 1 - 1e-6), label, reduction="none")
    positive = label * mask
    negative = (1 - label) * mask
    positive_count = int(positive.sum())
    negative_count = min(int(negative.sum()), max(positive_count * 3, 1))
    hardest = torch.topk((entropy * negative).flatten(), negative_count).values
    balanced = ((entropy * positive).sum() + hardest.sum()) / (
        positive_count + negative_count + 1e-6
    )
    dice = 1 - 2 * (probabilities * label * mask).sum() / (
        (probabilities * mask).sum() + positive.sum() + 1e-6
    )
    return 5 * balanced + dice


def found_lines(probabilities):
    """The boxes that OnnxTextRecognizer makes of the map, in pixels of the map, before it widens
    the boxes narrower than high."""
    components = scipy.ndimage.label(probabilities > TEXT_THRESHOLD, np.ones((3, 3)))[0]
    lines = []
    for area in scipy.ndimage.find_objects(components):
        top, bottom, left, right = area[0].start, area[0].stop - 1, area[1].start, area[1].stop - 1
        width, height = right - left, bottom - top
        if (
            min(width, height) < 3
            or probabilities[top : bottom + 1, left : right + 1].mean() < LINE_THRESHOLD
        ):
            continue
        margin = growth_margin(width, height)
        if min(width, height) + 2 * margin < MINIMUM_SIDE:
            continue
        lines.append((left - margin, top - margin, right + margin, bottom + margin))
    return np.array(lines, np.float32).reshape(-1, 4)


def intersection_over_union(boxes, other_boxes):
    """The intersection over union of each box with each other box."""
    left = np.maximum(boxes[:, None, 0], other_boxes[None, :, 0])
    top = np.maximum(boxes[:, None, 1], other_boxes[None, :, 1])
    right = np.minimum(boxes[:, None, 2], other_boxes[None, :, 2])
    bottom = np.minimum(boxes[:, None, 3], other_boxes[None, :, 3])
    intersection = np.clip(right - left, 0, None) * np.clip(bottom - top, 0, None)
    areas = (boxes[:, 2] - boxes[:, 0]) * (boxes[:, 3] - boxes[:, 1])
    other_areas = (other_boxes[:, 2] - other_boxes[:, 0]) * (other_boxes[:, 3] - other_boxes[:, 1])
    return intersection / (areas[:, None] + other_areas[None, :] - intersection + 1e-6)


def evaluate(model, pages, side):
    """The share of the lines found, and the share of the found boxes that are lines. A box and a
    line match with an intersection over union of 0.5 or more. A found box with its center in an
    area out of the loss does not count."""
    model.eval()
    found_line_count, line_count, right_box_count, box_count = 0, 0, 0, 0
    with torch.no_grad():
        for page in pages:
            pixels, _, mask, lines = sample(page, side)
            probabilities = model(pixels[None].to(DEVICE))[0, 0].cpu().numpy()
            predicted = found_lines(probabilities)
            matches = intersection_over_union(lines, predicted)
            found_line_count += int((matches.max(1, initial=0) >= 0.5).sum())
            line_count += len(lines)
            for box in predicted:
                center = mask.numpy()[
                    int(np.clip((box[1] + box[3]) / 2, 0, mask.shape[0] - 1)),
                    int(np.clip((box[0] + box[2]) / 2, 0, mask.shape[1] - 1)),
                ]
                if center == 0:
                    continue
                box_count += 1
                right_box_count += intersection_over_union(box[None], lines).max(initial=0) >= 0.5
    model.train()
    return found_line_count / max(1, line_count), right_box_count / max(1, box_count)


def main():
    data, model_path, output, epochs = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
    sides = [int(side) for side in sys.argv[5].split(",")]
    os.makedirs(output, exist_ok=True)
    random.seed(0)
    torch.manual_seed(0)
    training, validation = [], []
    for directory in data.split(","):
        workers = sorted(
            glob.glob(os.path.join(directory, "*")), key=lambda path: int(os.path.basename(path))
        )
        for worker in workers:
            pages = sorted(
                path
                for path in glob.glob(os.path.join(worker, "*.png"))
                if os.path.exists(path[:-4] + ".tsv")
            )
            (validation if worker == workers[-1] else training).extend(pages)
    validation = validation[:150]
    print(f"{len(training)} pages for training, {len(validation)} for validation", flush=True)
    model = OnnxModule(model_path).to(DEVICE)
    teacher = OnnxModule(model_path).to(DEVICE).eval()
    for parameter in teacher.parameters():
        parameter.requires_grad_(False)
    for side in sides:
        print(
            f"before, side {side}: lines found {{:.4f}}, boxes right {{:.4f}}".format(
                *evaluate(model, validation, side)
            ),
            flush=True,
        )
    loader = torch.utils.data.DataLoader(
        CropDataset(training, sides),
        batch_size=8,
        shuffle=True,
        num_workers=8,
        drop_last=True,
        persistent_workers=True,
    )
    optimizer = torch.optim.Adam(model.parameters(), lr=LEARNING_RATE)
    step_count = epochs * len(loader)
    scheduler = torch.optim.lr_scheduler.OneCycleLR(
        optimizer, max_lr=LEARNING_RATE, total_steps=step_count, pct_start=0.05
    )
    for epoch in range(epochs):
        start, losses = time.time(), []
        for pixels, label, mask in loader:
            pixels, mask = pixels.to(DEVICE), mask.to(DEVICE)
            probabilities = model(pixels)[:, 0]
            value = loss(probabilities, label.to(DEVICE), mask)
            if DISTILLATION:
                with torch.no_grad():
                    target = teacher(pixels)[:, 0]
                unlabeled = 1 - mask
                entropy = F.binary_cross_entropy(
                    probabilities.clamp(1e-6, 1 - 1e-6), target, reduction="none"
                )
                value = value + DISTILLATION * (entropy * unlabeled).sum() / (
                    unlabeled.sum() + 1e-6
                )
            optimizer.zero_grad()
            value.backward()
            optimizer.step()
            scheduler.step()
            losses.append(value.item())
        model.save(os.path.join(output, f"detection-{epoch}.onnx"))
        results = [evaluate(model, validation, side) for side in sides]
        print(
            f"epoch {epoch}: loss {np.mean(losses):.4f}, {time.time() - start:.0f} s, "
            + ", ".join(
                f"side {side}: lines found {found:.4f}, boxes right {right:.4f}"
                for side, (found, right) in zip(sides, results)
            ),
            flush=True,
        )


if __name__ == "__main__":
    main()
