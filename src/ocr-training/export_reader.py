"""Exports a checkpoint of TinyReader, or of FastReader with READER_MODEL set to fast, to ONNX for
lines READER_HEIGHT pixels high. The basic graph optimizations of ONNX Runtime fold Conv and
BatchNormalization.

export_reader.py <checkpoint> <output.onnx>
"""

import collections
import os
import sys

import onnx
import onnxruntime as ort
import torch

from fast_reader import FastReader
from tiny_reader import HEIGHT, TinyReader

model = (FastReader() if os.environ.get("READER_MODEL") == "fast" else TinyReader()).eval()
model.load_state_dict(torch.load(sys.argv[1], map_location="cpu"))
raw = sys.argv[2] + ".raw.onnx"
torch.onnx.export(
    model,
    torch.zeros(1, 3, HEIGHT, 320),
    raw,
    input_names=["x"],
    output_names=["logits"],
    dynamic_axes={"x": {3: "width"}, "logits": {1: "steps"}},
    opset_version=17,
    dynamo=False,
)
options = ort.SessionOptions()
options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
options.optimized_model_filepath = sys.argv[2]
ort.InferenceSession(raw, options, providers=["CPUExecutionProvider"])
count_by_operator = collections.Counter(node.op_type for node in onnx.load(sys.argv[2]).graph.node)
print(dict(count_by_operator.most_common()))
