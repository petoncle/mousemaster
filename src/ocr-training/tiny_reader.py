"""The PP-OCRv6 tiny reader for lines READER_HEIGHT pixels high, 32 by default. The last pool
averages the height, and the width by READER_STEP / 4: the reader gives one output every READER_STEP
pixels, 4 by default. The output layer has one class per character of the file that
READER_CHARACTERS names, plus the blank and the space. The default file is
v6-without-cjk-and-hangul.txt."""

import os
import unicodedata

import torch
import torch.nn.functional as F
from transformers import PPOCRV6TinyRecForTextRecognition

HEIGHT = int(os.environ.get("READER_HEIGHT", "32"))
STEP = int(os.environ.get("READER_STEP", "4"))
characters = (
    open(os.environ.get("READER_CHARACTERS", "v6-without-cjk-and-hangul.txt"), encoding="utf-8")
    .read()
    .split("\n")[:-1]
)
SPACE = len(characters) + 1
CLASS_COUNT = len(characters) + 2
CLASS_INDEX_BY_CHARACTER = {character: index + 1 for index, character in enumerate(characters)}
CLASS_INDEX_BY_CHARACTER[" "] = SPACE
LOOK_ALIKE_BY_CHARACTER = dict(zip("АВЕКМНОРСТХЅІЈаеорсухѕіјЁёЇї", "ABEKMHOPCTXSIJaeopcyxsijËëÏï"))


def look_alike(character):
    if character in LOOK_ALIKE_BY_CHARACTER:
        return LOOK_ALIKE_BY_CHARACTER[character]
    base = "".join(
        code_point
        for code_point in unicodedata.normalize("NFD", character)
        if not unicodedata.combining(code_point)
    )
    return base if base != character else None


class TinyReader(torch.nn.Module):
    def __init__(self):
        super().__init__()
        model = PPOCRV6TinyRecForTextRecognition.from_pretrained(
            "PaddlePaddle/PP-OCRv6_tiny_rec_safetensors"
        )
        self.backbone = model.model.backbone
        head = model.head
        self.conv1, self.norm1, self.conv2, self.norm2 = (
            head.conv1,
            head.norm1,
            head.conv2,
            head.norm2,
        )
        self.act = head.act_fn
        self.fc1 = head.fc1
        self.fc2 = torch.nn.Linear(head.fc1.out_features, CLASS_COUNT)

    def start_from(self, checkpoint, checkpoint_characters):
        """Loads a reader of other characters. A character keeps its output weights, and a new
        character takes those of the character it looks like, if any."""
        state = torch.load(checkpoint, map_location="cpu")
        weight, bias = state.pop("fc2.weight"), state.pop("fc2.bias")
        self.load_state_dict(state, strict=False)
        row_by_character = {
            character: index + 1 for index, character in enumerate(checkpoint_characters)
        }
        row_by_character |= {"": 0, " ": len(checkpoint_characters) + 1}
        with torch.no_grad():
            for index, character in enumerate([""] + characters + [" "]):
                row = row_by_character.get(
                    character, row_by_character.get(look_alike(character) or "\0")
                )
                if row is not None:
                    self.fc2.weight[index] = weight[row]
                    self.fc2.bias[index] = bias[row]

    @staticmethod
    def normalized(x, normalization):
        return F.batch_norm(
            x,
            normalization.running_mean,
            normalization.running_var,
            normalization.weight,
            normalization.bias,
            normalization.training,
            normalization.momentum,
            normalization.eps,
        )

    def forward(self, pixels):
        features = self.backbone(pixels).feature_maps[-1]
        x = F.avg_pool2d(features, (HEIGHT // 16, STEP // 4))
        x = F.conv2d(x, self.conv1.weight.unsqueeze(2), padding=(0, 2), groups=self.conv1.groups)
        x = self.act(self.normalized(x, self.norm1))
        x = F.conv2d(x, self.conv2.weight.unsqueeze(2))
        x = self.act(self.normalized(x, self.norm2))
        return self.fc2(self.fc1(x.squeeze(2).transpose(1, 2)))
