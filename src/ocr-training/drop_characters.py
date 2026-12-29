"""Removes the outputs of characters from an ONNX TinyReader of export_reader.py. It removes the
columns of its last MatMul, the values of its last Add, and the lines of its character file. The
other outputs keep their logits.

drop_characters.py <model.onnx> <characters.txt> <output model.onnx> <output characters.txt>
<Unicode name prefix>

The characters whose Unicode name starts with the prefix go, such as GREEK for the Greek letters.
"""

import sys
import unicodedata

import numpy as np
import onnx
from onnx import numpy_helper

model_path, characters_path, output_model_path, output_characters_path, prefix = sys.argv[1:]
characters = open(characters_path, encoding="utf-8").read().split("\n")[:-1]
dropped = {
    index
    for index, character in enumerate(characters)
    if unicodedata.name(character[0], "").startswith(prefix)
}
kept = [index for index in range(len(characters)) if index not in dropped]
# Output 0 is the blank, then one output per character, then the space.
outputs = [0] + [index + 1 for index in kept] + [len(characters) + 1]
model = onnx.load(model_path)
nodes = model.graph.node
initializer_by_name = {initializer.name: initializer for initializer in model.graph.initializer}
matmul, add = nodes[-2], nodes[-1]
assert matmul.op_type == "MatMul" and add.op_type == "Add"
for name, axis in [
    (matmul.input[1], 1),
    (next(input_name for input_name in add.input if input_name in initializer_by_name), 0),
]:
    values = numpy_helper.to_array(initializer_by_name[name])
    assert values.shape[axis] == len(characters) + 2
    initializer_by_name[name].CopyFrom(
        numpy_helper.from_array(np.take(values, outputs, axis=axis), name)
    )
onnx.save(model, output_model_path)
with open(output_characters_path, "w", encoding="utf-8") as file:
    file.write("".join(characters[index] + "\n" for index in kept))
print(
    f"{len(dropped)} characters dropped:",
    "".join(characters[index] for index in sorted(dropped)),
)
