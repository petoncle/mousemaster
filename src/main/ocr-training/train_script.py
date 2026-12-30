"""Trains the script model, which tells which reader reads a line, on the lines of every reader, and
exports it to ONNX. text_script.py gives the class of a line. NoTextLineCorpus takes the no-text
lines from the training pages. Half of the training lines are cropped to a log-uniform width, from
half their height to their whole width: short words are then common.

train_script.py <data directories, comma separated> <output.onnx> <epochs>

With SCRIPT_START set to a script model in ONNX, it fine-tunes that model in place (onnx_torch) at
a lower learning rate. It saves the result in the same graph. With SCRIPT_VALIDATION set to data
directories, comma separated, the validation lines come from these directories only.

From each class, an epoch takes at most 4 times the lines of the script with the fewest lines, and
at most SCRIPT_MAXIMUM_LINE_COUNT. SCRIPT_HEIGHT is the height of the lines, 32 by default. With
READER_MARGINS, each line is cropped at its ink grown by the margins of a random box, as in
train_reader.py. The validation lines take the median margins.

With SCRIPT_NO_TEXT_OUTPUT_ONLY set, only the no-text output of SCRIPT_START trains. The other
outputs stay as they are: every line keeps the script that SCRIPT_START gives it.
"""

import glob
import math
import os
import random
import sys

import numpy as np
import onnx
import onnxruntime as ort
import torch
import torch.nn.functional as F
from PIL import Image

from onnx_torch import OnnxModule
from text_script import SCRIPTS, script_index
from train_reader import MARGINS, MEDIAN_MARGINS, crop_box, ink_box

HEIGHT = int(os.environ.get("SCRIPT_HEIGHT", "32"))
DEVICE = "cuda" if torch.cuda.is_available() else "mps"


class ScriptModel(torch.nn.Module):
    def __init__(self):
        super().__init__()
        channel_counts = [3, 24, 48, 96, 128]
        self.layers = torch.nn.ModuleList(
            torch.nn.Sequential(
                torch.nn.Conv2d(
                    channel_counts[i], channel_counts[i + 1], 3, stride=2, padding=1, bias=False
                ),
                torch.nn.BatchNorm2d(channel_counts[i + 1]),
                torch.nn.ReLU(),
            )
            for i in range(4)
        )
        self.output = torch.nn.Conv2d(128, len(SCRIPTS), 1)

    def forward(self, pixels):
        x = pixels
        for layer in self.layers:
            x = layer(x)
        return self.output(F.adaptive_avg_pool2d(x, 1))


def load(data):
    samples = []
    for labels in sorted(
        path
        for directory in data.split(",")
        for path in glob.glob(os.path.join(directory, "*", "labels.tsv"))
    ):
        directory = os.path.dirname(labels)
        for row in open(labels, encoding="utf-8"):
            path, text = row.rstrip("\n").split("\t", 1)
            samples.append((os.path.join(directory, path), script_index(text)))
    return samples


def pixels(path, margins):
    image = Image.open(path).convert("RGB")
    box = ink_box(path) if os.environ.get("READER_MARGINS") else (0, 0, *image.size)
    image = np.asarray(image.crop(crop_box(box, margins, image.size)))[:, :, ::-1].copy()
    image = torch.from_numpy(image).permute(2, 0, 1).float()[None] / 255
    width = max(8, min(1600, math.ceil(HEIGHT * image.shape[3] / image.shape[2])))
    return (
        F.interpolate(image, size=(HEIGHT, width), mode="bilinear", align_corners=False)[0] - 0.5
    ) / 0.5


class LineDataset(torch.utils.data.Dataset):
    def __init__(self, samples):
        self.samples = samples

    def __len__(self):
        return len(self.samples)

    def __getitem__(self, index):
        path, label = self.samples[index]
        image = pixels(path, MARGINS[random.randrange(len(MARGINS))])
        if random.random() < 0.5 and image.shape[2] > HEIGHT // 2:
            width = int(math.exp(random.uniform(math.log(HEIGHT // 2), math.log(image.shape[2]))))
            start = random.randint(0, image.shape[2] - width)
            image = image[:, :, start : start + width]
        return image, label


def collate(batch):
    width = max(image.shape[2] for image, _ in batch)
    images = torch.stack(
        [F.pad(image, (0, width - image.shape[2]), mode="replicate") for image, _ in batch]
    )
    return images, torch.tensor([label for _, label in batch])


def report(model, validation, stage):
    model.eval()
    confusion = np.zeros((len(SCRIPTS), len(SCRIPTS)), dtype=int)
    with torch.no_grad():
        for path, label in validation:
            confusion[
                label,
                model(pixels(path, MEDIAN_MARGINS)[None].to(DEVICE)).flatten().argmax().item(),
            ] += 1
    print(f"{stage}: accuracy {confusion.trace() / confusion.sum():.4f}", flush=True)
    print(confusion, flush=True)


def freeze_all_but_no_text_output(model):
    """Returns the weight and the bias of the output layer, where only the no-text row trains."""
    for parameter in model.parameters():
        parameter.requires_grad = False
    weight = next(
        parameter
        for parameter in model.parameters()
        if parameter.dim() == 4 and parameter.shape[0] == len(SCRIPTS)
    )
    bias = next(
        parameter
        for parameter in model.parameters()
        if parameter.dim() == 1 and parameter.shape[0] == len(SCRIPTS)
    )
    for parameter in (weight, bias):
        parameter.requires_grad = True
        mask = torch.zeros_like(parameter)
        mask[SCRIPTS.index("no-text")] = 1
        parameter.register_hook(lambda gradient, mask=mask: gradient * mask)
    return [weight, bias]


def main():
    data, output, epochs = sys.argv[1], sys.argv[2], int(sys.argv[3])
    random.seed(0)
    torch.manual_seed(0)
    samples = load(data)
    samples_by_script = [
        [sample for sample in samples if sample[1] == index] for index in range(len(SCRIPTS))
    ]
    print(
        {script: len(script_samples) for script, script_samples in zip(SCRIPTS, samples_by_script)},
        flush=True,
    )
    text_line_counts = [
        len(script_samples)
        for script, script_samples in zip(SCRIPTS, samples_by_script)
        if script != "no-text"
    ]
    line_count = min(
        min(text_line_counts) * 4,
        int(os.environ.get("SCRIPT_MAXIMUM_LINE_COUNT", "1000000000")),
    )
    validation_pool = (
        load(os.environ["SCRIPT_VALIDATION"]) if "SCRIPT_VALIDATION" in os.environ else samples
    )
    validation = []
    for index in range(len(SCRIPTS)):
        script_pool = [sample for sample in validation_pool if sample[1] == index]
        validation += random.sample(script_pool, min(500, len(script_pool)))
    validation_set = set(validation)
    pools = [
        [sample for sample in script_samples if sample not in validation_set]
        for script_samples in samples_by_script
    ]
    start = os.environ.get("SCRIPT_START")
    no_text_output_only = bool(os.environ.get("SCRIPT_NO_TEXT_OUTPUT_ONLY"))
    model = (OnnxModule(start) if start else ScriptModel()).to(DEVICE)
    optimizer = (
        torch.optim.AdamW(freeze_all_but_no_text_output(model), lr=2e-3, weight_decay=0)
        if no_text_output_only
        else torch.optim.AdamW(model.parameters(), lr=2e-4 if start else 2e-3, weight_decay=1e-4)
    )
    if start:
        report(model, validation, "before")
    for epoch in range(epochs):
        training = [
            sample for pool in pools for sample in random.sample(pool, min(len(pool), line_count))
        ]
        random.shuffle(training)
        loader = torch.utils.data.DataLoader(
            LineDataset(training), batch_size=64, num_workers=8, collate_fn=collate
        )
        model.train()
        for step, (images, labels) in enumerate(loader):
            loss = F.cross_entropy(model(images.to(DEVICE)).flatten(1), labels.to(DEVICE))
            optimizer.zero_grad()
            loss.backward()
            optimizer.step()
            if step % 500 == 0:
                print(f"epoch {epoch} step {step}/{len(loader)} loss {loss.item():.4f}", flush=True)
        report(model, validation, f"epoch {epoch}")
    if start:
        model.model.graph.input[0].type.tensor_type.shape.dim[2].dim_value = HEIGHT
        model.save(output)
        return
    model.cpu().eval()
    raw = output + ".raw.onnx"
    torch.onnx.export(
        model,
        torch.zeros(1, 3, HEIGHT, 320),
        raw,
        input_names=["x"],
        output_names=["scripts"],
        dynamic_axes={"x": {3: "width"}},
        opset_version=17,
        dynamo=False,
    )
    options = ort.SessionOptions()
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    options.optimized_model_filepath = output
    ort.InferenceSession(raw, options, providers=["CPUExecutionProvider"])
    print(sorted({node.op_type for node in onnx.load(output).graph.node}))


if __name__ == "__main__":
    main()
