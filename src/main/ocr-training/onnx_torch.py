"""Runs the ONNX graph of the text detection model or of the script model with PyTorch. The weights
of the graph are the parameters. Trained weights go back into the same graph: the engine then runs
the same operators.
"""

import onnx
import torch
import torch.nn.functional as F
from onnx import numpy_helper


def run(operator, arguments, attributes):
    if operator == "Conv" or operator == "ConvTranspose":
        x, weight = arguments[0], arguments[1]
        bias = arguments[2] if len(arguments) > 2 else None
        top, left, bottom, right = attributes.get("pads", [0, 0, 0, 0])
        strides = attributes.get("strides", [1, 1])
        dilations = attributes.get("dilations", [1, 1])
        if attributes.get("auto_pad", b"NOTSET") != b"NOTSET":
            assert operator == "Conv" and attributes["auto_pad"] == b"SAME_UPPER"
            total_paddings = [
                max(0, (-(-size // stride) - 1) * stride + (kernel_size - 1) * dilation + 1 - size)
                for size, stride, kernel_size, dilation in zip(
                    x.shape[2:], strides, weight.shape[2:], dilations
                )
            ]
            top, left, bottom, right = (
                total_paddings[0] // 2,
                total_paddings[1] // 2,
                total_paddings[0] - total_paddings[0] // 2,
                total_paddings[1] - total_paddings[1] // 2,
            )
        if operator == "ConvTranspose":
            assert top == bottom and left == right
            return F.conv_transpose2d(
                x,
                weight,
                bias,
                strides,
                (top, left),
                attributes.get("output_padding", [0, 0]),
                attributes.get("group", 1),
                dilations,
            )
        if top != bottom or left != right:
            x, top, left = F.pad(x, (left, right, top, bottom)), 0, 0
        return F.conv2d(
            x, weight, bias, strides, (top, left), dilations, attributes.get("group", 1)
        )
    if operator == "Mul":
        return arguments[0] * arguments[1]
    if operator == "Add":
        return arguments[0] + arguments[1]
    if operator == "Div":
        return arguments[0] / arguments[1]
    if operator == "Relu":
        return F.relu(arguments[0])
    if operator == "Sigmoid":
        return torch.sigmoid(arguments[0])
    if operator == "Erf":
        return torch.erf(arguments[0])
    if operator == "HardSigmoid":
        return torch.clamp(attributes["alpha"] * arguments[0] + attributes["beta"], 0, 1)
    if operator == "GlobalAveragePool":
        return arguments[0].mean((2, 3), keepdim=True)
    if operator == "ReduceMean":
        return arguments[0].mean(
            tuple(attributes["axes"]), keepdim=bool(attributes.get("keepdims", 1))
        )
    if operator == "Resize":
        assert (
            attributes["mode"] == b"nearest"
            and attributes["coordinate_transformation_mode"] == b"asymmetric"
        )
        return F.interpolate(
            arguments[0], scale_factor=tuple(arguments[2][2:].tolist()), mode="nearest"
        )
    if operator == "Concat":
        return torch.cat(arguments, attributes["axis"])
    if operator == "MaxPool":
        assert attributes["auto_pad"] == b"SAME_UPPER" and attributes["strides"] == [1, 1]
        size = attributes["kernel_shape"][0]
        return F.max_pool2d(
            F.pad(arguments[0], (0, size - 1, 0, size - 1), value=float("-inf")), size, 1
        )
    raise ValueError(operator)


class OnnxModule(torch.nn.Module):
    def __init__(self, path):
        super().__init__()
        self.model = onnx.load(path)
        self.weight_key_by_name = {}
        self.weights = torch.nn.ParameterDict()
        self.constant_by_name = {}
        for initializer in self.model.graph.initializer:
            array = torch.from_numpy(numpy_helper.to_array(initializer).copy())
            if initializer.name.startswith("helper.constant"):
                self.constant_by_name[initializer.name] = array
            else:
                key = f"w{len(self.weights)}"
                self.weight_key_by_name[initializer.name] = key
                self.weights[key] = torch.nn.Parameter(array)
        self.nodes = [
            (
                node.op_type,
                list(node.input),
                node.output[0],
                {
                    attribute.name: onnx.helper.get_attribute_value(attribute)
                    for attribute in node.attribute
                },
            )
            for node in self.model.graph.node
        ]

    def forward(self, x):
        value_by_name = {self.model.graph.input[0].name: x}
        for operator, inputs, output, attributes in self.nodes:
            arguments = []
            for name in inputs:
                if name in self.weight_key_by_name:
                    arguments.append(self.weights[self.weight_key_by_name[name]])
                elif name in self.constant_by_name:
                    constant = self.constant_by_name[name]
                    arguments.append(constant if operator == "Resize" else constant.to(x.device))
                else:
                    arguments.append(value_by_name.get(name))
            value_by_name[output] = run(operator, arguments, attributes)
        return value_by_name[self.model.graph.output[0].name]

    def save(self, path):
        for initializer in self.model.graph.initializer:
            if initializer.name in self.weight_key_by_name:
                weight = self.weights[self.weight_key_by_name[initializer.name]]
                initializer.CopyFrom(
                    numpy_helper.from_array(weight.detach().cpu().numpy(), initializer.name)
                )
        onnx.save(self.model, path)
