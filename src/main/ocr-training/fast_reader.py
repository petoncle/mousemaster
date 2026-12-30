"""The reader of the fast engine, for lines READER_HEIGHT pixels high, 32 by default. Depthwise
separable convolutions bring the rows down to one. The first layer keeps the rows and the next one
halves them, for the marks over and under the letters. The mean layer adds the mean of the line to
every step: a short word then gets the size of the letters of its line. Two context layers see nine
steps. The reader gives one output every READER_STEP pixels, 4 by default. The output layer has one
class per character of the file that READER_CHARACTERS names, plus the blank and the space.

READER_FAST_SCALE multiplies the channel count of every layer, 0.75 by default. With READER_STEP
above 4, a pool averages READER_STEP / 4 steps into one before the mean layer, as TinyReader does.
With READER_FAST_NARROWING set, a layer of that many channels comes before the output layer. The
output layer of a script of many characters then has less work. OnnxModel runs every layer.
"""

import os

import torch

from tiny_reader import CLASS_COUNT, HEIGHT, STEP

SCALE = float(os.environ.get("READER_FAST_SCALE", "0.75"))
NARROWING_CHANNEL_COUNT = int(os.environ.get("READER_FAST_NARROWING", "0"))


def channel_count(full_count):
    return max(8, round(full_count * SCALE / 8) * 8)


FEATURE_CHANNEL_COUNT = channel_count(192)


def separable(input_channel_count, output_channel_count, stride):
    return [
        torch.nn.Conv2d(
            input_channel_count,
            input_channel_count,
            3,
            stride,
            1,
            groups=input_channel_count,
            bias=False,
        ),
        torch.nn.BatchNorm2d(input_channel_count),
        torch.nn.ReLU(),
        torch.nn.Conv2d(input_channel_count, output_channel_count, 1, bias=False),
        torch.nn.BatchNorm2d(output_channel_count),
        torch.nn.ReLU(),
    ]


def context():
    return [
        torch.nn.Conv2d(
            FEATURE_CHANNEL_COUNT,
            FEATURE_CHANNEL_COUNT,
            (1, 5),
            padding=(0, 2),
            groups=FEATURE_CHANNEL_COUNT,
            bias=False,
        ),
        torch.nn.BatchNorm2d(FEATURE_CHANNEL_COUNT),
        torch.nn.ReLU(),
        torch.nn.Conv2d(FEATURE_CHANNEL_COUNT, FEATURE_CHANNEL_COUNT, 1, bias=False),
        torch.nn.BatchNorm2d(FEATURE_CHANNEL_COUNT),
        torch.nn.ReLU(),
    ]


class FastReader(torch.nn.Module):
    def __init__(self):
        super().__init__()
        layers = [
            torch.nn.Conv2d(3, channel_count(16), 3, (1, 2), 1, bias=False),
            torch.nn.BatchNorm2d(channel_count(16)),
            torch.nn.ReLU(),
        ]
        for input_channel_count, output_channel_count, stride in [
            (16, 32, (2, 1)),
            (32, 64, 2),
            (64, 64, 1),
            (64, 128, (2, 1)),
            (128, 128, 1),
        ]:
            layers += separable(
                channel_count(input_channel_count), channel_count(output_channel_count), stride
            )
        layers += [
            torch.nn.Conv2d(
                channel_count(128),
                channel_count(128),
                (HEIGHT // 8, 1),
                groups=channel_count(128),
                bias=False,
            ),
            torch.nn.BatchNorm2d(channel_count(128)),
            torch.nn.ReLU(),
            torch.nn.Conv2d(channel_count(128), FEATURE_CHANNEL_COUNT, 1, bias=False),
            torch.nn.BatchNorm2d(FEATURE_CHANNEL_COUNT),
            torch.nn.ReLU(),
        ]
        self.features = torch.nn.Sequential(*layers)
        self.mean_layer = torch.nn.Conv2d(FEATURE_CHANNEL_COUNT, FEATURE_CHANNEL_COUNT, 1)
        self.context = torch.nn.Sequential(*context(), *context())
        self.narrowing = (
            torch.nn.Conv2d(FEATURE_CHANNEL_COUNT, NARROWING_CHANNEL_COUNT, 1)
            if NARROWING_CHANNEL_COUNT
            else torch.nn.Identity()
        )
        self.head = torch.nn.Conv2d(
            NARROWING_CHANNEL_COUNT or FEATURE_CHANNEL_COUNT, CLASS_COUNT, 1
        )

    def forward(self, pixels):
        x = self.features(pixels)
        if STEP > 4:
            x = torch.nn.functional.avg_pool2d(x, (1, STEP // 4))
        x = x + self.mean_layer(torch.nn.functional.adaptive_avg_pool2d(x, 1))
        x = self.context(x)
        return self.head(self.narrowing(x)).squeeze(2).transpose(1, 2)
