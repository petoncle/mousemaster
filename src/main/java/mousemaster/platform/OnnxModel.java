package mousemaster.platform;

import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorSpecies;
import mousemaster.Os;
import mousemaster.platform.macos.Accelerate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Runs an ONNX model that has one input and one output, with the operations of the text
 * detection and text recognition models. A last Softmax is left out: it keeps the order of the
 * values.
 */
public class OnnxModel {

    /** data can be longer than the shape needs: ArrayPool gives arrays up to twice as long. */
    public record Tensor(int[] shape, float[] data) {

        int valueCountFrom(int firstDimension) {
            int valueCount = 1;
            for (int dimension = firstDimension; dimension < shape.length; dimension++)
                valueCount *= shape[dimension];
            return valueCount;
        }

    }

    public static final class ArrayPool {

        private final TreeMap<Integer, List<float[]>> arraysByLength = new TreeMap<>();
        private final Lock lock = new ReentrantLock();

        /** An array at least as long and at most twice as long, or else a new one. */
        float[] take(int length) {
            lock.lock();
            try {
                Map.Entry<Integer, List<float[]>> entry = arraysByLength.ceilingEntry(length);
                if (entry == null || entry.getKey() > 2 * length)
                    return new float[length];
                float[] array = entry.getValue().removeLast();
                if (entry.getValue().isEmpty())
                    arraysByLength.remove(entry.getKey());
                return array;
            }
            finally {
                lock.unlock();
            }
        }

        void add(float[] array) {
            lock.lock();
            try {
                arraysByLength.computeIfAbsent(array.length, length -> new ArrayList<>())
                              .add(array);
            }
            finally {
                lock.unlock();
            }
        }

    }

    /**
     * fusedNodes: a Concat that gives the input channels of a convolution, then the nodes that
     * the convolution applies to its output, in order. The first input of a fused node is the
     * output before it, or for the Concat, the first input of the convolution.
     */
    private record Node(String operation, List<String> inputs, String output,
                        Map<String, float[]> valuesByAttributeName,
                        Map<String, String> textByAttributeName, List<Node> fusedNodes) {

        int[] ints(String attributeName, int... defaultValue) {
            float[] values = valuesByAttributeName.get(attributeName);
            if (values == null)
                return defaultValue;
            int[] ints = new int[values.length];
            for (int index = 0; index < values.length; index++)
                ints[index] = (int) values[index];
            return ints;
        }

        Tensor input(int index, Map<String, Tensor> tensorByName) {
            return index < inputs.size() && !inputs.get(index).isEmpty() ?
                    tensorByName.get(inputs.get(index)) : null;
        }

        List<String> allInputs() {
            List<String> allInputs = new ArrayList<>(inputs);
            for (Node fusedNode : fusedNodes)
                allInputs.addAll(fusedNode.inputs().subList(1, fusedNode.inputs().size()));
            return allInputs;
        }

    }

    interface Range {
        void run(int from, int to);
    }

    private static final VectorSpecies<Float> species = FloatVector.SPECIES_PREFERRED;
    /** Without 128-bit vectors, in a native image for any x86-64 processor, the Vector API runs in
     *  Java, far slower than plain loops. The plain loops then do all the work. */
    public static final boolean vectorApiCompiled = species.vectorBitSize() >= 128;
    static final int threadCount = Runtime.getRuntime().availableProcessors();
    /** The fewest multiply-adds of a chunk of an operation that runs on its own thread. */
    private static final int minChunkMultiplyAddCount = 1 << 18;
    /** More chunks than threads let fast cores take more chunks than slow cores. */
    private static final int maxChunkCountPerThread = 4;
    /** The values of the input matrix of a band of a convolution, in a model that is not
     *  parallel. The count keeps the matrix small. */
    private static final int bandValueCount = 1 << 15;
    /** channelAverage sums blocks of this many values in float vectors, and the blocks in
     *  double. */
    private static final int averageBlockValueCount = 4096;
    private static final float[] erfNumerator = {-2.72614225801306e-10f, 2.77068142495902e-08f,
            -2.10102402082508e-06f, -5.69250639462346e-05f, -7.34990630326855e-04f,
            -2.95459980854025e-03f, -1.60960333262415e-02f};
    private static final float[] erfDenominator = {-1.45660718464996e-05f,
            -2.13374055278905e-04f, -1.68282697438203e-03f, -7.37332916720468e-03f,
            -1.42647390514189e-02f};

    private final boolean parallel;
    private final List<Node> nodes = new ArrayList<>();
    private final Map<String, Tensor> initializerByName = new HashMap<>();
    private final List<List<String>> deadInputsByNodeIndex = new ArrayList<>();
    /** For the convolutions of stride 1 larger than 1x1. */
    private final Map<String, float[][]> kernelsByWeightName = new HashMap<>();
    private String inputName, outputName;
    private int[] inputShape;

    /** With parallel, an operation with much work runs in chunks on several threads. */
    public OnnxModel(byte[] bytes, boolean parallel) {
        this.parallel = parallel;
        Reader model = new Reader(bytes, 0, bytes.length);
        while (model.hasMore()) {
            int tag = model.tag();
            if (tag >>> 3 == 7)
                readGraph(model.message());
            else
                model.skip(tag & 7);
        }
        if (nodes.getLast().operation().equals("Softmax"))
            outputName = nodes.removeLast().inputs().getFirst();
        fuseGelus();
        fuseConcatenations();
        fuseIntoConvolutions();
        for (Node node : nodes)
            if (node.operation().equals("Conv") && node.ints("group", 1)[0] == 1 &&
                Arrays.equals(node.ints("strides", 1, 1), new int[]{1, 1}) &&
                initializerByName.get(node.inputs().get(1)).valueCountFrom(2) > 1)
                kernelsByWeightName.computeIfAbsent(node.inputs().get(1),
                        name -> kernels(initializerByName.get(name)));
        Map<String, Integer> lastUseIndexByName = new HashMap<>();
        for (int index = 0; index < nodes.size(); index++) {
            deadInputsByNodeIndex.add(new ArrayList<>());
            for (String input : nodes.get(index).allInputs())
                lastUseIndexByName.put(input, index);
        }
        lastUseIndexByName.forEach((name, lastUseIndex) -> {
            if (!name.isEmpty() && !initializerByName.containsKey(name))
                deadInputsByNodeIndex.get(lastUseIndex).add(name);
        });
    }

    private Map<String, Integer> useCountByName() {
        Map<String, Integer> useCountByName = new HashMap<>();
        for (Node node : nodes)
            for (String input : node.allInputs())
                useCountByName.merge(input, 1, Integer::sum);
        return useCountByName;
    }

    /** Replaces the 5 nodes of each (erf(x / a) + b) * x * c by one Gelu node. */
    private void fuseGelus() {
        Map<String, Integer> useCountByName = useCountByName();
        for (int index = 0; index + 4 < nodes.size(); index++) {
            Node divide = nodes.get(index), erf = nodes.get(index + 1), add = nodes.get(index + 2);
            Node multiply = nodes.get(index + 3), scale = nodes.get(index + 4);
            String x = divide.inputs().getFirst();
            if (divide.operation().equals("Div") && erf.operation().equals("Erf") &&
                add.operation().equals("Add") && multiply.operation().equals("Mul") &&
                scale.operation().equals("Mul") &&
                erf.inputs().equals(List.of(divide.output())) &&
                add.inputs().getFirst().equals(erf.output()) &&
                multiply.inputs().equals(List.of(x, add.output())) &&
                scale.inputs().getFirst().equals(multiply.output()) &&
                initializerByName.containsKey(divide.inputs().get(1)) &&
                initializerByName.containsKey(add.inputs().get(1)) &&
                initializerByName.containsKey(scale.inputs().get(1)) &&
                Stream.of(divide, erf, add, multiply)
                      .allMatch(node -> useCountByName.get(node.output()) == 1)) {
                nodes.set(index, new Node("Gelu", List.of(x, divide.inputs().get(1),
                        add.inputs().get(1), scale.inputs().get(1)), scale.output(), Map.of(),
                        Map.of(), List.of()));
                nodes.subList(index + 1, index + 5).clear();
            }
        }
    }

    /** Only a Conv of a stride larger than 1 copies its input channels. It can copy them from the
     *  inputs of the Concat before it. */
    private void fuseConcatenations() {
        Map<String, Integer> useCountByName = useCountByName();
        for (int index = 0; index + 1 < nodes.size(); index++) {
            Node concatenation = nodes.get(index), convolution = nodes.get(index + 1);
            if (concatenation.operation().equals("Concat") &&
                convolution.operation().equals("Conv") && convolution.ints("group", 1)[0] == 1 &&
                !Arrays.equals(convolution.ints("strides", 1, 1), new int[]{1, 1}) &&
                convolution.inputs().getFirst().equals(concatenation.output()) &&
                useCountByName.get(concatenation.output()) == 1) {
                List<String> inputs = new ArrayList<>(convolution.inputs());
                inputs.set(0, concatenation.inputs().getFirst());
                nodes.set(index + 1, new Node("Conv", inputs, convolution.output(),
                        convolution.valuesByAttributeName(), convolution.textByAttributeName(),
                        List.of(concatenation)));
                nodes.remove(index);
            }
        }
    }

    /**
     * A convolution applies the nodes after it to each chunk of its output while the chunk is in
     * the cache. The Add after a convolution of a pooled tensor stays: it spreads the one value of
     * each channel over its other input.
     */
    private void fuseIntoConvolutions() {
        Map<String, Integer> useCountByName = useCountByName();
        Set<String> pooledShapeOperations =
                Set.of("Conv", "Relu", "Sigmoid", "HardSigmoid", "Gelu", "BatchNormalization");
        Set<String> pooledTensors = new HashSet<>();
        for (Node node : nodes)
            if (node.operation().equals("GlobalAveragePool") ||
                node.operation().equals("ReduceMean") ||
                pooledShapeOperations.contains(node.operation()) &&
                pooledTensors.contains(node.inputs().getFirst()))
                pooledTensors.add(node.output());
        for (int index = 0; index < nodes.size(); index++) {
            Node convolution = nodes.get(index);
            boolean transposed = convolution.operation().equals("ConvTranspose");
            if (!transposed && !convolution.operation().equals("Conv"))
                continue;
            int channelCount =
                    initializerByName.get(convolution.inputs().get(1)).shape()[transposed ? 1 : 0];
            List<Node> fusedNodes = new ArrayList<>(convolution.fusedNodes());
            String output = convolution.output();
            while (index + 1 < nodes.size() && useCountByName.getOrDefault(output, 0) == 1) {
                Node next = nodes.get(index + 1);
                List<String> nextInputs = new ArrayList<>(next.inputs());
                if (!nextInputs.remove(output) || !(next.operation().equals("Relu") ||
                      next.operation().equals("Gelu") || next.operation().equals("Sigmoid") ||
                      next.operation().equals("Add") && nextInputs.size() == 1 &&
                      !pooledTensors.contains(output) &&
                      (!initializerByName.containsKey(nextInputs.getFirst()) ||
                       initializerByName.get(nextInputs.getFirst()).data().length ==
                       channelCount)))
                    break;
                nextInputs.addFirst(output);
                fusedNodes.add(new Node(next.operation(), nextInputs, next.output(),
                        next.valuesByAttributeName(), next.textByAttributeName(), List.of()));
                output = next.output();
                nodes.remove(index + 1);
            }
            if (!fusedNodes.isEmpty())
                nodes.set(index, new Node(convolution.operation(), convolution.inputs(), output,
                        convolution.valuesByAttributeName(), convolution.textByAttributeName(),
                        fusedNodes));
        }
    }

    private void readGraph(Reader graph) {
        Map<String, int[]> inputShapeByName = new LinkedHashMap<>();
        while (graph.hasMore()) {
            int tag = graph.tag();
            switch (tag >>> 3) {
                case 1 -> nodes.add(node(graph.message()));
                case 5 -> {
                    Reader initializer = graph.message();
                    initializerByName.put(tensorName(initializer), tensor(initializer));
                }
                case 11 -> {
                    Reader input = graph.message();
                    inputShapeByName.put(valueName(input.copy()), valueShape(input));
                }
                case 12 -> outputName = valueName(graph.message());
                default -> graph.skip(tag & 7);
            }
        }
        inputName = inputShapeByName.keySet().stream()
                                    .filter(name -> !initializerByName.containsKey(name))
                                    .findFirst().orElseThrow();
        inputShape = inputShapeByName.get(inputName);
    }

    /** The sizes of the dimensions of the input, 0 for a dimension of any size. */
    public int[] inputShape() {
        return inputShape;
    }

    private static Node node(Reader reader) {
        List<String> inputs = new ArrayList<>();
        String output = null, operation = null;
        Map<String, float[]> valuesByAttributeName = new HashMap<>();
        Map<String, String> textByAttributeName = new HashMap<>();
        while (reader.hasMore()) {
            int tag = reader.tag();
            switch (tag >>> 3) {
                case 1 -> inputs.add(reader.string());
                case 2 -> output = reader.string();
                case 4 -> operation = reader.string();
                case 5 -> readAttribute(reader.message(), valuesByAttributeName,
                        textByAttributeName);
                default -> reader.skip(tag & 7);
            }
        }
        return new Node(operation, inputs, output, valuesByAttributeName, textByAttributeName,
                List.of());
    }

    private static void readAttribute(Reader reader, Map<String, float[]> valuesByAttributeName,
                                      Map<String, String> textByAttributeName) {
        String name = null, text = null;
        List<Float> values = new ArrayList<>();
        while (reader.hasMore()) {
            int tag = reader.tag();
            int wireType = tag & 7;
            switch (tag >>> 3) {
                case 1 -> name = reader.string();
                case 2 -> values.add(reader.fixedFloat());
                case 3 -> values.add((float) reader.varint());
                case 4 -> text = reader.string();
                case 7 -> {
                    if (wireType == 2) {
                        Reader packed = reader.message();
                        while (packed.hasMore())
                            values.add(packed.fixedFloat());
                    }
                    else
                        values.add(reader.fixedFloat());
                }
                case 8 -> {
                    if (wireType == 2) {
                        Reader packed = reader.message();
                        while (packed.hasMore())
                            values.add((float) packed.varint());
                    }
                    else
                        values.add((float) reader.varint());
                }
                default -> reader.skip(wireType);
            }
        }
        float[] floats = new float[values.size()];
        for (int index = 0; index < floats.length; index++)
            floats[index] = values.get(index);
        if (text == null)
            valuesByAttributeName.put(name, floats);
        else
            textByAttributeName.put(name, text);
    }

    private static String valueName(Reader reader) {
        String name = null;
        while (reader.hasMore()) {
            int tag = reader.tag();
            if (tag >>> 3 == 1)
                name = reader.string();
            else
                reader.skip(tag & 7);
        }
        return name;
    }

    /** The sizes of the dimensions of a value, 0 for a dimension of any size. */
    private static int[] valueShape(Reader reader) {
        Reader shape = field(field(field(reader, 2), 1), 2);
        List<Integer> sizes = new ArrayList<>();
        while (shape.hasMore()) {
            int tag = shape.tag();
            if (tag >>> 3 == 1) {
                Reader dimension = shape.message();
                int size = 0;
                while (dimension.hasMore()) {
                    int dimensionTag = dimension.tag();
                    if (dimensionTag >>> 3 == 1)
                        size = (int) dimension.varint();
                    else
                        dimension.skip(dimensionTag & 7);
                }
                sizes.add(size);
            }
            else
                shape.skip(tag & 7);
        }
        return sizes.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The message in the field of the number, or an empty message without that field. */
    private static Reader field(Reader reader, int number) {
        while (reader.hasMore()) {
            int tag = reader.tag();
            if (tag >>> 3 == number)
                return reader.message();
            reader.skip(tag & 7);
        }
        return reader;
    }

    private static String tensorName(Reader reader) {
        Reader copy = reader.copy();
        String name = null;
        while (copy.hasMore()) {
            int tag = copy.tag();
            if (tag >>> 3 == 8)
                name = copy.string();
            else
                copy.skip(tag & 7);
        }
        return name;
    }

    private static Tensor tensor(Reader reader) {
        List<Integer> dimensions = new ArrayList<>();
        int dataType = 1;
        List<Float> values = new ArrayList<>();
        byte[] raw = null;
        while (reader.hasMore()) {
            int tag = reader.tag();
            int wireType = tag & 7;
            switch (tag >>> 3) {
                case 1 -> {
                    if (wireType == 2) {
                        Reader packed = reader.message();
                        while (packed.hasMore())
                            dimensions.add((int) packed.varint());
                    }
                    else
                        dimensions.add((int) reader.varint());
                }
                case 2 -> dataType = (int) reader.varint();
                case 4 -> {
                    Reader packed = reader.message();
                    while (packed.hasMore())
                        values.add(packed.fixedFloat());
                }
                case 7 -> {
                    Reader packed = reader.message();
                    while (packed.hasMore())
                        values.add((float) packed.varint());
                }
                case 9 -> raw = reader.bytes();
                default -> reader.skip(wireType);
            }
        }
        int[] shape = dimensions.stream().mapToInt(Integer::intValue).toArray();
        float[] data;
        if (raw == null) {
            data = new float[values.size()];
            for (int index = 0; index < data.length; index++)
                data[index] = values.get(index);
        }
        else {
            Reader rawReader = new Reader(raw, 0, raw.length);
            data = new float[raw.length / (dataType == 7 ? 8 : 4)];
            for (int index = 0; index < data.length; index++)
                data[index] = dataType == 7 ? rawReader.fixedLong() : rawReader.fixedFloat();
        }
        return new Tensor(shape, data);
    }

    public Tensor run(Tensor input, ArrayPool arrayPool) {
        Map<String, Tensor> tensorByName = new HashMap<>(initializerByName);
        tensorByName.put(inputName, input);
        Map<float[], Integer> tensorCountByArray = new IdentityHashMap<>();
        for (int index = 0; index < nodes.size(); index++) {
            Node node = nodes.get(index);
            Tensor firstInput = node.input(0, tensorByName);
            Tensor output = output(node, tensorByName, arrayPool);
            tensorByName.put(node.output(), output);
            // A Squeeze gives the array of its input to its output. An array of the input of the
            // model or of an initializer has no count: the pool never takes it.
            if (output.data() != firstInput.data() ||
                tensorCountByArray.containsKey(output.data()))
                tensorCountByArray.merge(output.data(), 1, Integer::sum);
            for (String deadInput : deadInputsByNodeIndex.get(index)) {
                float[] array = tensorByName.remove(deadInput).data();
                Integer tensorCount =
                        tensorCountByArray.computeIfPresent(array, (key, count) -> count - 1);
                if (tensorCount != null && tensorCount == 0)
                    arrayPool.add(array);
            }
        }
        return tensorByName.get(outputName);
    }

    private Tensor output(Node node, Map<String, Tensor> tensorByName, ArrayPool arrayPool) {
        Tensor x = node.input(0, tensorByName);
        return switch (node.operation()) {
            case "Conv" -> convolution(x, node.input(1, tensorByName),
                    node.input(2, tensorByName), node, tensorByName, arrayPool);
            case "ConvTranspose" -> transposedConvolution(x, node.input(1, tensorByName),
                    node.input(2, tensorByName), node, tensorByName, arrayPool);
            case "Add", "Mul", "Div" -> elementwise(x, node.input(1, tensorByName),
                    node.operation(), arrayPool);
            case "Gelu" -> geluTensor(x, node.input(1, tensorByName).data()[0],
                    node.input(2, tensorByName).data()[0], node.input(3, tensorByName).data()[0],
                    arrayPool);
            case "Relu" -> clampedTensor(x, 1, 0, 0, Float.MAX_VALUE, arrayPool);
            case "HardSigmoid" -> clampedTensor(x,
                    node.valuesByAttributeName().getOrDefault("alpha", new float[]{0.2f})[0],
                    node.valuesByAttributeName().getOrDefault("beta", new float[]{0.5f})[0], 0,
                    1, arrayPool);
            case "Sigmoid" -> sigmoidTensor(x, arrayPool);
            case "BatchNormalization" -> batchNormalization(x, node.input(1, tensorByName),
                    node.input(2, tensorByName), node.input(3, tensorByName),
                    node.input(4, tensorByName),
                    node.valuesByAttributeName().getOrDefault("epsilon", new float[]{1e-5f})[0],
                    arrayPool);
            case "GlobalAveragePool", "ReduceMean" -> channelAverage(x);
            case "AveragePool" -> averagePool(x, node.ints("kernel_shape"), node.ints("strides"),
                    arrayPool);
            case "MaxPool" -> maxPool(x, node.ints("kernel_shape"), arrayPool);
            case "Resize" -> resize(x, node.input(2, tensorByName), node.input(3, tensorByName),
                    arrayPool);
            case "Concat" -> concatenation(node, tensorByName, arrayPool);
            case "Identity" -> x;
            case "Squeeze" -> squeeze(x, axis(node, tensorByName));
            case "Unsqueeze" -> unsqueeze(x, axis(node, tensorByName));
            case "Transpose" -> transpose(x, arrayPool);
            case "MatMul" -> matrixProduct(x, node.input(1, tensorByName), arrayPool);
            default -> throw new IllegalStateException("No ONNX operation " + node.operation());
        };
    }

    /** The axis of a Squeeze or an Unsqueeze: an attribute before opset 13, an input after. */
    private static int axis(Node node, Map<String, Tensor> tensorByName) {
        return node.valuesByAttributeName().containsKey("axes") ? node.ints("axes")[0] :
                (int) node.input(1, tensorByName).data()[0];
    }

    void overRange(int count, long multiplyAddCount, Range range) {
        int chunkCount = parallel ? (int) Math.min(
                Math.min(count, threadCount * maxChunkCountPerThread),
                multiplyAddCount / minChunkMultiplyAddCount) : 1;
        if (chunkCount <= 1)
            range.run(0, count);
        else
            IntStream.range(0, chunkCount).parallel().forEach(chunk ->
                    range.run(chunk * count / chunkCount, (chunk + 1) * count / chunkCount));
    }

    private Tensor convolution(Tensor x, Tensor weight, Tensor bias, Node node,
                               Map<String, Tensor> tensorByName, ArrayPool arrayPool) {
        int[] strides = node.ints("strides", 1, 1);
        int[] pads = "SAME_UPPER".equals(node.textByAttributeName().get("auto_pad")) ?
                new int[]{0, 0, weight.shape()[2] - 1, weight.shape()[3] - 1} :
                node.ints("pads", 0, 0, 0, 0);
        List<Tensor> concatenationInputs = !node.fusedNodes().isEmpty() &&
                node.fusedNodes().getFirst().operation().equals("Concat") ?
                node.fusedNodes().getFirst().inputs().stream().map(tensorByName::get).toList() :
                List.of(x);
        int inputChannelCount =
                concatenationInputs.stream().mapToInt(input -> input.shape()[1]).sum();
        int height = x.shape()[2], width = x.shape()[3];
        int outputChannelCount = weight.shape()[0];
        int kernelHeight = weight.shape()[2], kernelWidth = weight.shape()[3];
        int outputHeight = (height + pads[0] + pads[2] - kernelHeight) / strides[0] + 1;
        int outputWidth = (width + pads[1] + pads[3] - kernelWidth) / strides[1] + 1;
        int outputSize = outputHeight * outputWidth;
        float[] biases = bias == null ? null : bias.data();
        float[] output = arrayPool.take(outputChannelCount * outputSize);
        Tensor tensor =
                new Tensor(new int[]{1, outputChannelCount, outputHeight, outputWidth}, output);
        if (node.ints("group", 1)[0] > 1)
            depthwiseConvolution(x, weight, biases, strides, pads, tensor, node, tensorByName);
        else if (kernelHeight == 1 && kernelWidth == 1 && strides[0] == 1 && strides[1] == 1 &&
                 pads[0] == 0 && pads[1] == 0)
            overRange(outputSize, (long) outputChannelCount * inputChannelCount * outputSize,
                    (from, to) -> {
                        fillBiases(biases, outputChannelCount, output, from, outputSize, to - from);
                        addMatrixProduct(weight.data(), outputChannelCount, inputChannelCount,
                                x.data(), from, outputSize, output, from, outputSize, to - from);
                        applyFusedNodes(node, tensorByName, output, outputSize, 0,
                                outputChannelCount, from, to);
                    });
        else if (strides[0] == 1 && strides[1] == 1) {
            float[][] kernels = kernelsByWeightName.get(node.inputs().get(1));
            overRange(outputHeight,
                    (long) outputChannelCount * inputChannelCount * kernels.length * outputSize,
                    (fromY, toY) -> {
                        for (int outputY = fromY; outputY < toY; outputY++) {
                            int outputRow = outputY * outputWidth;
                            fillBiases(biases, outputChannelCount, output, outputRow, outputSize,
                                    outputWidth);
                            for (int kernelY = 0; kernelY < kernelHeight; kernelY++) {
                                int inputY = outputY - pads[0] + kernelY;
                                if (inputY < 0 || inputY >= height)
                                    continue;
                                for (int kernelX = 0; kernelX < kernelWidth; kernelX++) {
                                    int fromX = Math.max(0, pads[1] - kernelX);
                                    int toX = Math.min(outputWidth, width + pads[1] - kernelX);
                                    addMatrixProduct(kernels[kernelY * kernelWidth + kernelX],
                                            outputChannelCount, inputChannelCount, x.data(),
                                            inputY * width + fromX - pads[1] + kernelX,
                                            height * width, output, outputRow + fromX,
                                            outputSize, toX - fromX);
                                }
                            }
                        }
                        applyFusedNodes(node, tensorByName, output, outputSize, 0,
                                outputChannelCount, fromY * outputWidth, toY * outputWidth);
                    });
        }
        else {
            int innerSize = inputChannelCount * kernelHeight * kernelWidth;
            float[][] planeData = new float[inputChannelCount][];
            int[] planeStarts = new int[inputChannelCount];
            for (int index = 0, channel = 0; index < concatenationInputs.size(); index++) {
                Tensor concatenationInput = concatenationInputs.get(index);
                for (int inputChannel = 0; inputChannel < concatenationInput.shape()[1];
                     inputChannel++, channel++) {
                    planeData[channel] = concatenationInput.data();
                    planeStarts[channel] = inputChannel * height * width;
                }
            }
            int bandHeight = (int) Math.max(1, parallel ? minChunkMultiplyAddCount /
                    ((long) outputChannelCount * innerSize * outputWidth) :
                    bandValueCount / ((long) innerSize * outputWidth));
            int bandCount = (outputHeight + bandHeight - 1) / bandHeight;
            overRange(bandCount, (long) outputChannelCount * innerSize * outputSize, (from, to) -> {
                float[] inputMatrix = arrayPool.take(innerSize * bandHeight * outputWidth);
                for (int band = from; band < to; band++) {
                    int fromY = band * bandHeight;
                    int toY = Math.min(outputHeight, fromY + bandHeight);
                    int bandSize = (toY - fromY) * outputWidth;
                    for (int channel = 0; channel < inputChannelCount; channel++)
                        for (int kernelY = 0; kernelY < kernelHeight; kernelY++)
                            for (int kernelX = 0; kernelX < kernelWidth; kernelX++) {
                                int matrixRow = ((channel * kernelHeight + kernelY) *
                                                 kernelWidth + kernelX) * bandSize;
                                int fromX = Math.max(0,
                                        (pads[1] - kernelX + strides[1] - 1) / strides[1]);
                                int toX = Math.min(outputWidth,
                                        (width + pads[1] - kernelX + strides[1] - 1) / strides[1]);
                                for (int outputY = fromY; outputY < toY; outputY++) {
                                    int inputY = outputY * strides[0] - pads[0] + kernelY;
                                    int matrixIndex =
                                            matrixRow + (outputY - fromY) * outputWidth;
                                    if (inputY < 0 || inputY >= height) {
                                        Arrays.fill(inputMatrix, matrixIndex,
                                                matrixIndex + outputWidth, 0);
                                        continue;
                                    }
                                    Arrays.fill(inputMatrix, matrixIndex, matrixIndex + fromX,
                                            0);
                                    Arrays.fill(inputMatrix, matrixIndex + toX,
                                            matrixIndex + outputWidth, 0);
                                    int inputRow = planeStarts[channel] + inputY * width -
                                                   pads[1] + kernelX;
                                    if (strides[1] == 1)
                                        System.arraycopy(planeData[channel], inputRow + fromX,
                                                inputMatrix, matrixIndex + fromX, toX - fromX);
                                    else
                                        copy(planeData[channel], inputRow + fromX * strides[1],
                                                strides[1], inputMatrix, matrixIndex + fromX,
                                                toX - fromX);
                                }
                            }
                    fillBiases(biases, outputChannelCount, output, fromY * outputWidth, outputSize,
                            bandSize);
                    addMatrixProduct(weight.data(), outputChannelCount, innerSize, inputMatrix, 0,
                            bandSize, output, fromY * outputWidth, outputSize, bandSize);
                    applyFusedNodes(node, tensorByName, output, outputSize, 0, outputChannelCount,
                            fromY * outputWidth, toY * outputWidth);
                }
                arrayPool.add(inputMatrix);
            });
        }
        return tensor;
    }

    /** The weights of the convolution for each position of its kernel, as a matrix of the output
     *  channels by the input channels. */
    private static float[][] kernels(Tensor weight) {
        int outputChannelCount = weight.shape()[0], inputChannelCount = weight.shape()[1];
        float[][] kernels = new float[weight.shape()[2] * weight.shape()[3]][];
        for (int kernelIndex = 0; kernelIndex < kernels.length; kernelIndex++) {
            kernels[kernelIndex] = new float[outputChannelCount * inputChannelCount];
            for (int index = 0; index < kernels[kernelIndex].length; index++)
                kernels[kernelIndex][index] = weight.data()[index * kernels.length + kernelIndex];
        }
        return kernels;
    }

    private void depthwiseConvolution(Tensor x, Tensor weight, float[] biases, int[] strides,
                                      int[] pads, Tensor output, Node node,
                                      Map<String, Tensor> tensorByName) {
        int channelCount = x.shape()[1], height = x.shape()[2], width = x.shape()[3];
        int kernelHeight = weight.shape()[2], kernelWidth = weight.shape()[3];
        int outputHeight = output.shape()[2], outputWidth = output.shape()[3];
        float[] input = x.data(), outputData = output.data();
        overRange(channelCount,
                (long) channelCount * outputHeight * outputWidth * kernelHeight * kernelWidth,
                (from, to) -> {
                    for (int channel = from; channel < to; channel++)
                        for (int outputY = 0; outputY < outputHeight; outputY++) {
                            int outputRow = (channel * outputHeight + outputY) * outputWidth;
                            if (strides[0] == 1 && strides[1] == 1) {
                                depthwiseRow(input, channel * height * width, height, width,
                                        weight.data(), channel * kernelHeight * kernelWidth,
                                        kernelHeight, kernelWidth, outputY - pads[0], pads[1],
                                        biases == null ? 0 : biases[channel], outputData,
                                        outputRow, outputWidth);
                                continue;
                            }
                            Arrays.fill(outputData, outputRow, outputRow + outputWidth,
                                    biases == null ? 0 : biases[channel]);
                            for (int kernelY = 0; kernelY < kernelHeight; kernelY++) {
                                int inputY = outputY * strides[0] - pads[0] + kernelY;
                                if (inputY < 0 || inputY >= height)
                                    continue;
                                for (int kernelX = 0; kernelX < kernelWidth; kernelX++) {
                                    float kernelWeight = weight.data()[
                                            (channel * kernelHeight + kernelY) * kernelWidth +
                                            kernelX];
                                    int fromX = Math.max(0,
                                            (pads[1] - kernelX + strides[1] - 1) / strides[1]);
                                    int toX = Math.min(outputWidth,
                                            (width + pads[1] - kernelX + strides[1] - 1) /
                                            strides[1]);
                                    int inputRow = (channel * height + inputY) * width -
                                                   pads[1] + kernelX;
                                    addMultiple(kernelWeight, input,
                                            inputRow + fromX * strides[1], strides[1], outputData,
                                            outputRow + fromX, toX - fromX);
                                }
                            }
                        }
                    applyFusedNodes(node, tensorByName, outputData, outputHeight * outputWidth,
                            from, to, 0, outputHeight * outputWidth);
                });
    }

    /** The sums of 4 vectors of the output row stay in registers for all the positions of the
     *  kernel. */
    private static void depthwiseRow(float[] input, int planeStart, int height, int width,
                                     float[] weights, int kernelStart, int kernelHeight,
                                     int kernelWidth, int firstInputY, int padX, float bias,
                                     float[] output, int outputRow, int outputWidth) {
        int length = species.length();
        int from = Math.min(outputWidth, padX);
        int to = Math.max(from, Math.min(outputWidth, width + padX - kernelWidth + 1));
        int vectorTo = from + vectorBound(to - from);
        int x = from;
        for (; x + 4 * length <= vectorTo; x += 4 * length) {
            FloatVector sum0 = FloatVector.broadcast(species, bias), sum1 = sum0, sum2 = sum0,
                    sum3 = sum0;
            for (int kernelY = 0; kernelY < kernelHeight; kernelY++) {
                int inputY = firstInputY + kernelY;
                if (inputY < 0 || inputY >= height)
                    continue;
                int row = planeStart + inputY * width + x - padX;
                for (int kernelX = 0; kernelX < kernelWidth; kernelX++) {
                    FloatVector weightValue = FloatVector.broadcast(species,
                            weights[kernelStart + kernelY * kernelWidth + kernelX]);
                    sum0 = weightValue.fma(FloatVector.fromArray(species, input, row + kernelX),
                            sum0);
                    sum1 = weightValue.fma(FloatVector.fromArray(species, input,
                            row + kernelX + length), sum1);
                    sum2 = weightValue.fma(FloatVector.fromArray(species, input,
                            row + kernelX + 2 * length), sum2);
                    sum3 = weightValue.fma(FloatVector.fromArray(species, input,
                            row + kernelX + 3 * length), sum3);
                }
            }
            sum0.intoArray(output, outputRow + x);
            sum1.intoArray(output, outputRow + x + length);
            sum2.intoArray(output, outputRow + x + 2 * length);
            sum3.intoArray(output, outputRow + x + 3 * length);
        }
        for (; x + length <= vectorTo; x += length) {
            FloatVector sum = FloatVector.broadcast(species, bias);
            for (int kernelY = 0; kernelY < kernelHeight; kernelY++) {
                int inputY = firstInputY + kernelY;
                if (inputY < 0 || inputY >= height)
                    continue;
                int row = planeStart + inputY * width + x - padX;
                for (int kernelX = 0; kernelX < kernelWidth; kernelX++)
                    sum = FloatVector.broadcast(species,
                                    weights[kernelStart + kernelY * kernelWidth + kernelX])
                            .fma(FloatVector.fromArray(species, input, row + kernelX), sum);
            }
            sum.intoArray(output, outputRow + x);
        }
        for (int outputX = 0; outputX < outputWidth; outputX++) {
            if (outputX == from)
                outputX = Math.max(outputX, x);
            if (outputX >= outputWidth)
                break;
            float sum = bias;
            for (int kernelY = 0; kernelY < kernelHeight; kernelY++) {
                int inputY = firstInputY + kernelY;
                if (inputY < 0 || inputY >= height)
                    continue;
                for (int kernelX = 0; kernelX < kernelWidth; kernelX++) {
                    int inputX = outputX - padX + kernelX;
                    if (inputX >= 0 && inputX < width)
                        sum = Math.fma(weights[kernelStart + kernelY * kernelWidth + kernelX],
                                input[planeStart + inputY * width + inputX], sum);
                }
            }
            output[outputRow + outputX] = sum;
        }
    }

    /** The kernel is as large as the stride, so the kernel positions do not overlap. For each
     *  input row, one product gives the output of all the kernel positions. */
    private Tensor transposedConvolution(Tensor x, Tensor weight, Tensor bias, Node node,
                                         Map<String, Tensor> tensorByName, ArrayPool arrayPool) {
        int inputChannelCount = x.shape()[1], height = x.shape()[2], width = x.shape()[3];
        int outputChannelCount = weight.shape()[1];
        int kernelHeight = weight.shape()[2], kernelWidth = weight.shape()[3];
        int positionCount = kernelHeight * kernelWidth;
        int rowCount = positionCount * outputChannelCount;
        int size = height * width, outputWidth = width * kernelWidth;
        float[] biases = bias == null ? null : bias.data();
        float[] output = arrayPool.take(outputChannelCount * size * positionCount);
        float[] kernel = arrayPool.take(rowCount * inputChannelCount);
        for (int position = 0; position < positionCount; position++)
            for (int outputChannel = 0; outputChannel < outputChannelCount; outputChannel++)
                for (int inputChannel = 0; inputChannel < inputChannelCount; inputChannel++)
                    kernel[(position * outputChannelCount + outputChannel) * inputChannelCount +
                           inputChannel] = weight.data()[(inputChannel * outputChannelCount +
                                                          outputChannel) * positionCount +
                                                         position];
        overRange(height, (long) rowCount * inputChannelCount * size, (fromY, toY) -> {
            float[] product = arrayPool.take(rowCount * width);
            for (int y = fromY; y < toY; y++) {
                for (int row = 0; row < rowCount; row++)
                    Arrays.fill(product, row * width, (row + 1) * width,
                            biases == null ? 0 : biases[row % outputChannelCount]);
                addMatrixProduct(kernel, rowCount, inputChannelCount, x.data(), y * width, size,
                        product, 0, width, width);
                for (int row = 0; row < rowCount; row++) {
                    int position = row / outputChannelCount;
                    int outputChannel = row % outputChannelCount;
                    int outputRow = (outputChannel * height * kernelHeight +
                                     y * kernelHeight + position / kernelWidth) * outputWidth +
                                    position % kernelWidth;
                    for (int inputX = 0; inputX < width; inputX++)
                        output[outputRow + inputX * kernelWidth] = product[row * width + inputX];
                }
                applyFusedNodes(node, tensorByName, output, size * positionCount, 0,
                        outputChannelCount, y * kernelHeight * outputWidth,
                        (y + 1) * kernelHeight * outputWidth);
            }
            arrayPool.add(product);
        });
        arrayPool.add(kernel);
        return new Tensor(new int[]{1, outputChannelCount, height * kernelHeight, outputWidth},
                output);
    }

    /**
     * A tile of 4 rows of c stays in registers. A row takes 4 vectors of 4 lanes, or else 2
     * vectors: AVX2 has 8 lanes and 16 registers. The columns of b stay in the cache for all the
     * rows.
     */
    private static void addMatrixProduct(float[] a, int rowCount, int innerSize, float[] b,
                                         int bStart, int bStride, float[] c, int cStart,
                                         int cStride, int columnCount) {
        if (Os.macos) {
            Accelerate.addMatrixProduct(a, rowCount, innerSize, b, bStart, bStride, c, cStart,
                    cStride, columnCount);
            return;
        }
        int length = species.length(), tileWidth = length == 4 ? 4 * length : 2 * length;
        int vectorColumnCount = vectorBound(columnCount);
        int tileColumnCount = vectorColumnCount / tileWidth * tileWidth;
        int blockRowCount = rowCount / 4 * 4;
        if (length == 4)
            for (int column = 0; column < tileColumnCount; column += tileWidth)
                for (int row = 0; row < blockRowCount; row += 4) {
                    int a0 = row * innerSize, a1 = a0 + innerSize, a2 = a1 + innerSize,
                            a3 = a2 + innerSize;
                    int c0 = cStart + row * cStride + column, c1 = c0 + cStride, c2 = c1 + cStride,
                            c3 = c2 + cStride;
                    FloatVector c00 = FloatVector.fromArray(species, c, c0);
                    FloatVector c01 = FloatVector.fromArray(species, c, c0 + length);
                    FloatVector c02 = FloatVector.fromArray(species, c, c0 + 2 * length);
                    FloatVector c03 = FloatVector.fromArray(species, c, c0 + 3 * length);
                    FloatVector c10 = FloatVector.fromArray(species, c, c1);
                    FloatVector c11 = FloatVector.fromArray(species, c, c1 + length);
                    FloatVector c12 = FloatVector.fromArray(species, c, c1 + 2 * length);
                    FloatVector c13 = FloatVector.fromArray(species, c, c1 + 3 * length);
                    FloatVector c20 = FloatVector.fromArray(species, c, c2);
                    FloatVector c21 = FloatVector.fromArray(species, c, c2 + length);
                    FloatVector c22 = FloatVector.fromArray(species, c, c2 + 2 * length);
                    FloatVector c23 = FloatVector.fromArray(species, c, c2 + 3 * length);
                    FloatVector c30 = FloatVector.fromArray(species, c, c3);
                    FloatVector c31 = FloatVector.fromArray(species, c, c3 + length);
                    FloatVector c32 = FloatVector.fromArray(species, c, c3 + 2 * length);
                    FloatVector c33 = FloatVector.fromArray(species, c, c3 + 3 * length);
                    for (int index = 0, bIndex = bStart + column; index < innerSize;
                         index++, bIndex += bStride) {
                        FloatVector b0 = FloatVector.fromArray(species, b, bIndex);
                        FloatVector b1 = FloatVector.fromArray(species, b, bIndex + length);
                        FloatVector b2 = FloatVector.fromArray(species, b, bIndex + 2 * length);
                        FloatVector b3 = FloatVector.fromArray(species, b, bIndex + 3 * length);
                        FloatVector aValue = FloatVector.broadcast(species, a[a0 + index]);
                        c00 = aValue.fma(b0, c00);
                        c01 = aValue.fma(b1, c01);
                        c02 = aValue.fma(b2, c02);
                        c03 = aValue.fma(b3, c03);
                        aValue = FloatVector.broadcast(species, a[a1 + index]);
                        c10 = aValue.fma(b0, c10);
                        c11 = aValue.fma(b1, c11);
                        c12 = aValue.fma(b2, c12);
                        c13 = aValue.fma(b3, c13);
                        aValue = FloatVector.broadcast(species, a[a2 + index]);
                        c20 = aValue.fma(b0, c20);
                        c21 = aValue.fma(b1, c21);
                        c22 = aValue.fma(b2, c22);
                        c23 = aValue.fma(b3, c23);
                        aValue = FloatVector.broadcast(species, a[a3 + index]);
                        c30 = aValue.fma(b0, c30);
                        c31 = aValue.fma(b1, c31);
                        c32 = aValue.fma(b2, c32);
                        c33 = aValue.fma(b3, c33);
                    }
                    c00.intoArray(c, c0);
                    c01.intoArray(c, c0 + length);
                    c02.intoArray(c, c0 + 2 * length);
                    c03.intoArray(c, c0 + 3 * length);
                    c10.intoArray(c, c1);
                    c11.intoArray(c, c1 + length);
                    c12.intoArray(c, c1 + 2 * length);
                    c13.intoArray(c, c1 + 3 * length);
                    c20.intoArray(c, c2);
                    c21.intoArray(c, c2 + length);
                    c22.intoArray(c, c2 + 2 * length);
                    c23.intoArray(c, c2 + 3 * length);
                    c30.intoArray(c, c3);
                    c31.intoArray(c, c3 + length);
                    c32.intoArray(c, c3 + 2 * length);
                    c33.intoArray(c, c3 + 3 * length);
                }
        else
            for (int column = 0; column < tileColumnCount; column += tileWidth)
                for (int row = 0; row < blockRowCount; row += 4) {
                    int a0 = row * innerSize, a1 = a0 + innerSize, a2 = a1 + innerSize,
                            a3 = a2 + innerSize;
                    int c0 = cStart + row * cStride + column, c1 = c0 + cStride,
                            c2 = c1 + cStride, c3 = c2 + cStride;
                    FloatVector c00 = FloatVector.fromArray(species, c, c0);
                    FloatVector c01 = FloatVector.fromArray(species, c, c0 + length);
                    FloatVector c10 = FloatVector.fromArray(species, c, c1);
                    FloatVector c11 = FloatVector.fromArray(species, c, c1 + length);
                    FloatVector c20 = FloatVector.fromArray(species, c, c2);
                    FloatVector c21 = FloatVector.fromArray(species, c, c2 + length);
                    FloatVector c30 = FloatVector.fromArray(species, c, c3);
                    FloatVector c31 = FloatVector.fromArray(species, c, c3 + length);
                    for (int index = 0, bIndex = bStart + column; index < innerSize;
                         index++, bIndex += bStride) {
                        FloatVector b0 = FloatVector.fromArray(species, b, bIndex);
                        FloatVector b1 = FloatVector.fromArray(species, b, bIndex + length);
                        FloatVector aValue = FloatVector.broadcast(species, a[a0 + index]);
                        c00 = aValue.fma(b0, c00);
                        c01 = aValue.fma(b1, c01);
                        aValue = FloatVector.broadcast(species, a[a1 + index]);
                        c10 = aValue.fma(b0, c10);
                        c11 = aValue.fma(b1, c11);
                        aValue = FloatVector.broadcast(species, a[a2 + index]);
                        c20 = aValue.fma(b0, c20);
                        c21 = aValue.fma(b1, c21);
                        aValue = FloatVector.broadcast(species, a[a3 + index]);
                        c30 = aValue.fma(b0, c30);
                        c31 = aValue.fma(b1, c31);
                    }
                    c00.intoArray(c, c0);
                    c01.intoArray(c, c0 + length);
                    c10.intoArray(c, c1);
                    c11.intoArray(c, c1 + length);
                    c20.intoArray(c, c2);
                    c21.intoArray(c, c2 + length);
                    c30.intoArray(c, c3);
                    c31.intoArray(c, c3 + length);
                }
        for (int row = 0; row < blockRowCount; row += 4) {
            int a0 = row * innerSize, a1 = a0 + innerSize, a2 = a1 + innerSize, a3 = a2 + innerSize;
            int column = tileColumnCount;
            for (; column + length <= vectorColumnCount; column += length) {
                int c0 = cStart + row * cStride + column, c1 = c0 + cStride, c2 = c1 + cStride,
                        c3 = c2 + cStride;
                FloatVector c00 = FloatVector.fromArray(species, c, c0);
                FloatVector c10 = FloatVector.fromArray(species, c, c1);
                FloatVector c20 = FloatVector.fromArray(species, c, c2);
                FloatVector c30 = FloatVector.fromArray(species, c, c3);
                for (int index = 0, bIndex = bStart + column; index < innerSize;
                     index++, bIndex += bStride) {
                    FloatVector b0 = FloatVector.fromArray(species, b, bIndex);
                    c00 = FloatVector.broadcast(species, a[a0 + index]).fma(b0, c00);
                    c10 = FloatVector.broadcast(species, a[a1 + index]).fma(b0, c10);
                    c20 = FloatVector.broadcast(species, a[a2 + index]).fma(b0, c20);
                    c30 = FloatVector.broadcast(species, a[a3 + index]).fma(b0, c30);
                }
                c00.intoArray(c, c0);
                c10.intoArray(c, c1);
                c20.intoArray(c, c2);
                c30.intoArray(c, c3);
            }
        }
        int row = blockRowCount;
        for (; row < rowCount; row++) {
            int a0 = row * innerSize;
            int column = 0;
            for (; column + 4 * length <= vectorColumnCount; column += 4 * length) {
                int c0 = cStart + row * cStride + column;
                FloatVector c00 = FloatVector.fromArray(species, c, c0);
                FloatVector c01 = FloatVector.fromArray(species, c, c0 + length);
                FloatVector c02 = FloatVector.fromArray(species, c, c0 + 2 * length);
                FloatVector c03 = FloatVector.fromArray(species, c, c0 + 3 * length);
                for (int index = 0, bIndex = bStart + column; index < innerSize;
                     index++, bIndex += bStride) {
                    FloatVector aValue = FloatVector.broadcast(species, a[a0 + index]);
                    c00 = aValue.fma(FloatVector.fromArray(species, b, bIndex), c00);
                    c01 = aValue.fma(FloatVector.fromArray(species, b, bIndex + length), c01);
                    c02 = aValue.fma(FloatVector.fromArray(species, b, bIndex + 2 * length),
                            c02);
                    c03 = aValue.fma(FloatVector.fromArray(species, b, bIndex + 3 * length),
                            c03);
                }
                c00.intoArray(c, c0);
                c01.intoArray(c, c0 + length);
                c02.intoArray(c, c0 + 2 * length);
                c03.intoArray(c, c0 + 3 * length);
            }
            for (; column + length <= vectorColumnCount; column += length) {
                int c0 = cStart + row * cStride + column;
                FloatVector c00 = FloatVector.fromArray(species, c, c0);
                for (int index = 0, bIndex = bStart + column; index < innerSize;
                     index++, bIndex += bStride)
                    c00 = FloatVector.broadcast(species, a[a0 + index])
                                     .fma(FloatVector.fromArray(species, b, bIndex), c00);
                c00.intoArray(c, c0);
            }
        }
        for (int column = vectorColumnCount; column < columnCount; column++) {
            for (row = 0; row + 4 <= rowCount; row += 4) {
                int c0 = cStart + row * cStride + column, c1 = c0 + cStride, c2 = c1 + cStride,
                        c3 = c2 + cStride;
                int a0 = row * innerSize, a1 = a0 + innerSize, a2 = a1 + innerSize,
                        a3 = a2 + innerSize;
                float sum0 = c[c0], sum1 = c[c1], sum2 = c[c2], sum3 = c[c3];
                for (int index = 0, bIndex = bStart + column; index < innerSize;
                     index++, bIndex += bStride) {
                    float value = b[bIndex];
                    sum0 += a[a0 + index] * value;
                    sum1 += a[a1 + index] * value;
                    sum2 += a[a2 + index] * value;
                    sum3 += a[a3 + index] * value;
                }
                c[c0] = sum0;
                c[c1] = sum1;
                c[c2] = sum2;
                c[c3] = sum3;
            }
            for (; row < rowCount; row++) {
                int cIndex = cStart + row * cStride + column;
                float sum = c[cIndex];
                for (int index = 0; index < innerSize; index++)
                    sum += a[row * innerSize + index] * b[bStart + index * bStride + column];
                c[cIndex] = sum;
            }
        }
    }

    private static int vectorBound(int count) {
        return vectorApiCompiled ? species.loopBound(count) : 0;
    }

    /** Applies the fused nodes to the values from until to in the plane of each channel from
     *  fromChannel until toChannel. */
    private static void applyFusedNodes(Node convolution, Map<String, Tensor> tensorByName,
                                        float[] output, int planeSize, int fromChannel,
                                        int toChannel, int from, int to) {
        for (Node node : convolution.fusedNodes()) {
            float[] addend =
                    node.operation().equals("Add") ? node.input(1, tensorByName).data() : null;
            boolean bias = addend != null && node.input(1, tensorByName).valueCountFrom(2) == 1;
            boolean oneRange = from == 0 && to == planeSize && !bias;
            for (int channel = fromChannel; channel < (oneRange ? fromChannel + 1 : toChannel);
                 channel++) {
                int start = channel * planeSize + from;
                int end = oneRange ? toChannel * planeSize : start + to - from;
                switch (node.operation()) {
                    case "Concat" -> {
                    }
                    case "Relu" -> clamp(output, output, start, end, 1, 0, 0, Float.MAX_VALUE);
                    case "Gelu" -> gelu(output, output, start, end,
                            node.input(1, tensorByName).data()[0],
                            node.input(2, tensorByName).data()[0],
                            node.input(3, tensorByName).data()[0]);
                    case "Sigmoid" -> sigmoid(output, output, start, end);
                    default -> add(output, start, 1, addend, bias ? channel : start, bias ? 0 : 1,
                            output, start, end - start);
                }
            }
        }
    }

    private static void fillBiases(float[] biases, int channelCount, float[] output, int start,
                                   int planeSize, int size) {
        for (int channel = 0; channel < channelCount; channel++)
            Arrays.fill(output, channel * planeSize + start, channel * planeSize + start + size,
                    biases == null ? 0 : biases[channel]);
    }

    private static void copy(float[] source, int sourceIndex, int stride, float[] target,
                             int targetIndex, int count) {
        for (int index = 0; index < count; index++)
            target[targetIndex + index] = source[sourceIndex + index * stride];
    }

    private static void addMultiple(float multiplier, float[] input, int inputIndex,
                                    int inputStride, float[] output, int outputIndex, int count) {
        int index = 0;
        if (inputStride == 1) {
            FloatVector multiplierValue = FloatVector.broadcast(species, multiplier);
            for (int bound = vectorBound(count); index < bound; index += species.length())
                multiplierValue.fma(FloatVector.fromArray(species, input, inputIndex + index),
                                    FloatVector.fromArray(species, output, outputIndex + index))
                               .intoArray(output, outputIndex + index);
        }
        for (; index < count; index++)
            output[outputIndex + index] += multiplier * input[inputIndex + index * inputStride];
    }

    /** With the broadcasting of numpy, on up to 4 dimensions. */
    private Tensor elementwise(Tensor a, Tensor b, String operation, ArrayPool arrayPool) {
        int rank = Math.max(a.shape().length, b.shape().length);
        int[] shape = new int[4], aStrides = new int[4], bStrides = new int[4];
        int aStride = 1, bStride = 1;
        for (int dimension = 3; dimension >= 0; dimension--) {
            int fromEnd = 3 - dimension;
            int aSize = fromEnd < a.shape().length ? a.shape()[a.shape().length - 1 - fromEnd] : 1;
            int bSize = fromEnd < b.shape().length ? b.shape()[b.shape().length - 1 - fromEnd] : 1;
            shape[dimension] = Math.max(aSize, bSize);
            aStrides[dimension] = aSize == 1 ? 0 : aStride;
            bStrides[dimension] = bSize == 1 ? 0 : bStride;
            aStride *= aSize;
            bStride *= bSize;
        }
        int[] outputShape = Arrays.copyOfRange(shape, 4 - rank, 4);
        for (int dimension = 2; dimension >= 0 && aStrides[dimension] == aStrides[3] * shape[3] &&
                                bStrides[dimension] == bStrides[3] * shape[3]; dimension--) {
            shape[3] *= shape[dimension];
            shape[dimension] = 1;
        }
        float[] output = arrayPool.take(shape[0] * shape[1] * shape[2] * shape[3]);
        int rowCount = shape[0] * shape[1] * shape[2], columnCount = shape[3];
        boolean byRows = rowCount > 1;
        overRange(byRows ? rowCount : columnCount, (long) rowCount * columnCount, (from, to) -> {
            for (int row = byRows ? from : 0; row < (byRows ? to : 1); row++) {
                int i0 = row / (shape[1] * shape[2]), i1 = row / shape[2] % shape[1];
                int i2 = row % shape[2];
                int fromColumn = byRows ? 0 : from, count = byRows ? columnCount : to - from;
                int aIndex = i0 * aStrides[0] + i1 * aStrides[1] + i2 * aStrides[2] +
                             fromColumn * aStrides[3];
                int bIndex = i0 * bStrides[0] + i1 * bStrides[1] + i2 * bStrides[2] +
                             fromColumn * bStrides[3];
                int index = row * columnCount + fromColumn;
                switch (operation) {
                    case "Add" -> add(a.data(), aIndex, aStrides[3], b.data(), bIndex,
                            bStrides[3], output, index, count);
                    case "Mul" -> multiply(a.data(), aIndex, aStrides[3], b.data(), bIndex,
                            bStrides[3], output, index, count);
                    default -> divide(a.data(), aIndex, aStrides[3], b.data(), bIndex,
                            bStrides[3], output, index, count);
                }
            }
        });
        return new Tensor(outputShape, output);
    }

    private static void add(float[] a, int aIndex, int aStride, float[] b, int bIndex,
                            int bStride, float[] output, int index, int count) {
        int column = 0;
        if (aStride == 1 && bStride == 1)
            for (int bound = vectorBound(count); column < bound; column += species.length())
                FloatVector.fromArray(species, a, aIndex + column)
                           .add(FloatVector.fromArray(species, b, bIndex + column))
                           .intoArray(output, index + column);
        else if (aStride == 1 && bStride == 0) {
            FloatVector bValue = FloatVector.broadcast(species, b[bIndex]);
            for (int bound = vectorBound(count); column < bound; column += species.length())
                FloatVector.fromArray(species, a, aIndex + column).add(bValue)
                           .intoArray(output, index + column);
        }
        for (; column < count; column++)
            output[index + column] = a[aIndex + column * aStride] + b[bIndex + column * bStride];
    }

    private static void multiply(float[] a, int aIndex, int aStride, float[] b, int bIndex,
                                 int bStride, float[] output, int index, int count) {
        int column = 0;
        if (aStride == 1 && bStride == 1)
            for (int bound = vectorBound(count); column < bound; column += species.length())
                FloatVector.fromArray(species, a, aIndex + column)
                           .mul(FloatVector.fromArray(species, b, bIndex + column))
                           .intoArray(output, index + column);
        else if (aStride == 1 && bStride == 0) {
            FloatVector bValue = FloatVector.broadcast(species, b[bIndex]);
            for (int bound = vectorBound(count); column < bound; column += species.length())
                FloatVector.fromArray(species, a, aIndex + column).mul(bValue)
                           .intoArray(output, index + column);
        }
        for (; column < count; column++)
            output[index + column] = a[aIndex + column * aStride] * b[bIndex + column * bStride];
    }

    private static void divide(float[] a, int aIndex, int aStride, float[] b, int bIndex,
                               int bStride, float[] output, int index, int count) {
        int column = 0;
        if (aStride == 1 && bStride == 1)
            for (int bound = vectorBound(count); column < bound; column += species.length())
                FloatVector.fromArray(species, a, aIndex + column)
                           .div(FloatVector.fromArray(species, b, bIndex + column))
                           .intoArray(output, index + column);
        else if (aStride == 1 && bStride == 0) {
            FloatVector bValue = FloatVector.broadcast(species, b[bIndex]);
            for (int bound = vectorBound(count); column < bound; column += species.length())
                FloatVector.fromArray(species, a, aIndex + column).div(bValue)
                           .intoArray(output, index + column);
        }
        for (; column < count; column++)
            output[index + column] = a[aIndex + column * aStride] / b[bIndex + column * bStride];
    }

    private Tensor clampedTensor(Tensor x, float multiplier, float offset, float minimum,
                                 float maximum, ArrayPool arrayPool) {
        float[] input = x.data(), output = arrayPool.take(x.valueCountFrom(0));
        overRange(x.valueCountFrom(0), x.valueCountFrom(0), (from, to) ->
                clamp(input, output, from, to, multiplier, offset, minimum, maximum));
        return new Tensor(x.shape(), output);
    }

    /** min(max(multiplier * x + offset, minimum), maximum). */
    private static void clamp(float[] input, float[] output, int from, int to, float multiplier,
                              float offset, float minimum, float maximum) {
        int index = from;
        FloatVector multiplierValue = FloatVector.broadcast(species, multiplier);
        FloatVector offsetValue = FloatVector.broadcast(species, offset);
        FloatVector minimumValue = FloatVector.broadcast(species, minimum);
        FloatVector maximumValue = FloatVector.broadcast(species, maximum);
        for (int bound = from + vectorBound(to - from); index < bound;
             index += species.length())
            FloatVector.fromArray(species, input, index).fma(multiplierValue, offsetValue)
                       .max(minimumValue).min(maximumValue).intoArray(output, index);
        for (; index < to; index++)
            output[index] = Math.min(maximum,
                    Math.max(minimum, multiplier * input[index] + offset));
    }

    private Tensor geluTensor(Tensor x, float divisor, float offset, float multiplier,
                              ArrayPool arrayPool) {
        float[] input = x.data(), output = arrayPool.take(x.valueCountFrom(0));
        overRange(x.valueCountFrom(0), x.valueCountFrom(0), (from, to) ->
                gelu(input, output, from, to, divisor, offset, multiplier));
        return new Tensor(x.shape(), output);
    }

    /** (erf(x / divisor) + offset) * multiplier * x, with the rational approximation of erf of
     *  Eigen, within 5e-7. */
    private static void gelu(float[] input, float[] output, int from, int to, float divisor,
                             float offset, float multiplier) {
        int index = from;
        FloatVector minimum = FloatVector.broadcast(species, -4f);
        FloatVector maximum = FloatVector.broadcast(species, 4f);
        FloatVector divisorValue = FloatVector.broadcast(species, divisor);
        FloatVector offsetValue = FloatVector.broadcast(species, offset);
        FloatVector multiplierValue = FloatVector.broadcast(species, multiplier);
        FloatVector numerator0 = FloatVector.broadcast(species, erfNumerator[0]),
                numerator1 = FloatVector.broadcast(species, erfNumerator[1]),
                numerator2 = FloatVector.broadcast(species, erfNumerator[2]),
                numerator3 = FloatVector.broadcast(species, erfNumerator[3]),
                numerator4 = FloatVector.broadcast(species, erfNumerator[4]),
                numerator5 = FloatVector.broadcast(species, erfNumerator[5]),
                numerator6 = FloatVector.broadcast(species, erfNumerator[6]);
        FloatVector denominator0 = FloatVector.broadcast(species, erfDenominator[0]),
                denominator1 = FloatVector.broadcast(species, erfDenominator[1]),
                denominator2 = FloatVector.broadcast(species, erfDenominator[2]),
                denominator3 = FloatVector.broadcast(species, erfDenominator[3]),
                denominator4 = FloatVector.broadcast(species, erfDenominator[4]);
        for (int bound = from + vectorBound(to - from); index < bound;
             index += species.length()) {
            FloatVector inputVector = FloatVector.fromArray(species, input, index);
            FloatVector value = inputVector.div(divisorValue).max(minimum).min(maximum);
            FloatVector square = value.mul(value);
            FloatVector numerator = numerator0.fma(square, numerator1).fma(square, numerator2)
                                              .fma(square, numerator3).fma(square, numerator4)
                                              .fma(square, numerator5).fma(square, numerator6);
            FloatVector denominator = denominator0.fma(square, denominator1)
                                                  .fma(square, denominator2)
                                                  .fma(square, denominator3)
                                                  .fma(square, denominator4);
            numerator.mul(value).div(denominator).add(offsetValue).mul(multiplierValue)
                     .mul(inputVector).intoArray(output, index);
        }
        for (; index < to; index++) {
            float value = Math.max(-4f, Math.min(4f, input[index] / divisor));
            float square = value * value;
            float numerator = erfNumerator[0], denominator = erfDenominator[0];
            for (int term = 1; term < erfNumerator.length; term++)
                numerator = Math.fma(numerator, square, erfNumerator[term]);
            for (int term = 1; term < erfDenominator.length; term++)
                denominator = Math.fma(denominator, square, erfDenominator[term]);
            output[index] = (numerator * value / denominator + offset) * multiplier * input[index];
        }
    }

    private Tensor sigmoidTensor(Tensor x, ArrayPool arrayPool) {
        float[] output = arrayPool.take(x.valueCountFrom(0));
        overRange(x.valueCountFrom(0), x.valueCountFrom(0),
                (from, to) -> sigmoid(x.data(), output, from, to));
        return new Tensor(x.shape(), output);
    }

    private static void sigmoid(float[] input, float[] output, int from, int to) {
        for (int index = from; index < to; index++)
            output[index] = (float) (1 / (1 + Math.exp(-input[index])));
    }

    private static Tensor batchNormalization(Tensor x, Tensor scale, Tensor bias, Tensor average,
                                             Tensor variance, float epsilon,
                                             ArrayPool arrayPool) {
        int channelCount = x.shape()[1], size = x.valueCountFrom(2);
        float[] output = arrayPool.take(x.valueCountFrom(0));
        for (int channel = 0; channel < channelCount; channel++) {
            float multiplier = (float) (scale.data()[channel] /
                                        Math.sqrt(variance.data()[channel] + epsilon));
            float offset = bias.data()[channel] - average.data()[channel] * multiplier;
            for (int index = channel * size; index < (channel + 1) * size; index++)
                output[index] = x.data()[index] * multiplier + offset;
        }
        return new Tensor(x.shape(), output);
    }

    private Tensor channelAverage(Tensor x) {
        int channelCount = x.shape()[1], size = x.valueCountFrom(2);
        float[] output = new float[channelCount];
        overRange(channelCount, x.valueCountFrom(0), (from, to) -> {
            float[] lanes = new float[species.length()];
            for (int channel = from; channel < to; channel++) {
                double sum = 0;
                for (int block = channel * size; block < (channel + 1) * size;
                     block += averageBlockValueCount) {
                    int blockEnd = Math.min((channel + 1) * size, block + averageBlockValueCount);
                    int index = block;
                    FloatVector blockSum = FloatVector.zero(species);
                    for (int bound = block + vectorBound(blockEnd - block); index < bound;
                         index += species.length())
                        blockSum = blockSum.add(FloatVector.fromArray(species, x.data(), index));
                    blockSum.intoArray(lanes, 0);
                    for (float lane : lanes)
                        sum += lane;
                    for (; index < blockEnd; index++)
                        sum += x.data()[index];
                }
                output[channel] = (float) (sum / size);
            }
        });
        return new Tensor(new int[]{1, channelCount, 1, 1}, output);
    }

    private static Tensor averagePool(Tensor x, int[] kernel, int[] strides,
                                      ArrayPool arrayPool) {
        int channelCount = x.shape()[1], height = x.shape()[2], width = x.shape()[3];
        int outputHeight = (height - kernel[0]) / strides[0] + 1;
        int outputWidth = (width - kernel[1]) / strides[1] + 1;
        float[] output = arrayPool.take(channelCount * outputHeight * outputWidth);
        for (int channel = 0; channel < channelCount; channel++)
            for (int outputY = 0; outputY < outputHeight; outputY++)
                for (int outputX = 0; outputX < outputWidth; outputX++) {
                    float sum = 0;
                    for (int kernelY = 0; kernelY < kernel[0]; kernelY++)
                        for (int kernelX = 0; kernelX < kernel[1]; kernelX++)
                            sum += x.data()[(channel * height + outputY * strides[0] + kernelY) *
                                            width + outputX * strides[1] + kernelX];
                    output[(channel * outputHeight + outputY) * outputWidth + outputX] =
                            sum / (kernel[0] * kernel[1]);
                }
        return new Tensor(new int[]{1, channelCount, outputHeight, outputWidth}, output);
    }

    /** With a stride of 1 and the padding at the end, so the output keeps the input size. */
    private Tensor maxPool(Tensor x, int[] kernel, ArrayPool arrayPool) {
        int channelCount = x.shape()[1], height = x.shape()[2], width = x.shape()[3];
        float[] output = arrayPool.take(x.valueCountFrom(0));
        overRange(channelCount, (long) x.valueCountFrom(0) * kernel[0] * kernel[1], (from, to) -> {
            for (int channel = from; channel < to; channel++)
                for (int y = 0; y < height; y++) {
                    int outputRow = (channel * height + y) * width;
                    System.arraycopy(x.data(), outputRow, output, outputRow, width);
                    for (int kernelY = 0; kernelY < kernel[0] && y + kernelY < height; kernelY++)
                        for (int kernelX = 0; kernelX < kernel[1]; kernelX++) {
                            int inputRow = outputRow + kernelY * width + kernelX;
                            int count = width - kernelX, index = 0;
                            for (int bound = vectorBound(count); index < bound;
                                 index += species.length())
                                FloatVector.fromArray(species, output, outputRow + index)
                                           .max(FloatVector.fromArray(species, x.data(),
                                                   inputRow + index))
                                           .intoArray(output, outputRow + index);
                            for (; index < count; index++)
                                output[outputRow + index] = Math.max(output[outputRow + index],
                                        x.data()[inputRow + index]);
                        }
                }
        });
        return new Tensor(x.shape(), output);
    }

    /** The nearest neighbor resize with the asymmetric coordinates and floor. */
    private Tensor resize(Tensor x, Tensor scales, Tensor sizes, ArrayPool arrayPool) {
        int channelCount = x.shape()[1], height = x.shape()[2], width = x.shape()[3];
        int outputHeight, outputWidth;
        if (scales != null && scales.data().length == 4) {
            outputHeight = (int) (height * scales.data()[2]);
            outputWidth = (int) (width * scales.data()[3]);
        }
        else {
            outputHeight = (int) sizes.data()[2];
            outputWidth = (int) sizes.data()[3];
        }
        int rowCount = channelCount * outputHeight;
        float[] output = arrayPool.take(rowCount * outputWidth);
        int[] inputXs = new int[outputWidth];
        for (int outputX = 0; outputX < outputWidth; outputX++)
            inputXs[outputX] = Math.min(width - 1, outputX * width / outputWidth);
        overRange(rowCount, rowCount * outputWidth, (from, to) -> {
            for (int row = from; row < to; row++) {
                int channel = row / outputHeight, outputY = row % outputHeight;
                int inputRow = (channel * height +
                                Math.min(height - 1, outputY * height / outputHeight)) * width;
                int outputRow = row * outputWidth;
                for (int outputX = 0; outputX < outputWidth; outputX++)
                    output[outputRow + outputX] = x.data()[inputRow + inputXs[outputX]];
            }
        });
        return new Tensor(new int[]{1, channelCount, outputHeight, outputWidth}, output);
    }

    private Tensor concatenation(Node node, Map<String, Tensor> tensorByName, ArrayPool arrayPool) {
        List<Tensor> tensors = node.inputs().stream().map(tensorByName::get).toList();
        int channelCount = tensors.stream().mapToInt(tensor -> tensor.shape()[1]).sum();
        int size = tensors.stream().mapToInt(tensor -> tensor.valueCountFrom(0)).sum();
        float[] output = arrayPool.take(size);
        overRange(size, size, (from, to) -> {
            int tensorStart = 0;
            for (Tensor tensor : tensors) {
                int copyFrom = Math.max(from, tensorStart);
                int copyTo = Math.min(to, tensorStart + tensor.valueCountFrom(0));
                if (copyTo > copyFrom)
                    System.arraycopy(tensor.data(), copyFrom - tensorStart, output, copyFrom,
                            copyTo - copyFrom);
                tensorStart += tensor.valueCountFrom(0);
            }
        });
        int[] shape = tensors.getFirst().shape().clone();
        shape[1] = channelCount;
        return new Tensor(shape, output);
    }

    private static Tensor squeeze(Tensor x, int axis) {
        int[] shape = new int[x.shape().length - 1];
        for (int dimension = 0, index = 0; dimension < x.shape().length; dimension++)
            if (dimension != axis)
                shape[index++] = x.shape()[dimension];
        return new Tensor(shape, x.data());
    }

    private static Tensor unsqueeze(Tensor x, int axis) {
        int[] shape = new int[x.shape().length + 1];
        for (int dimension = 0, index = 0; dimension < shape.length; dimension++)
            shape[dimension] = dimension == axis ? 1 : x.shape()[index++];
        return new Tensor(shape, x.data());
    }

    /** The permutation 0, 2, 1 of a tensor of 3 dimensions. */
    private static Tensor transpose(Tensor x, ArrayPool arrayPool) {
        int rowCount = x.shape()[1], columnCount = x.shape()[2];
        float[] output = arrayPool.take(x.valueCountFrom(0));
        for (int row = 0; row < rowCount; row++)
            for (int column = 0; column < columnCount; column++)
                output[column * rowCount + row] = x.data()[row * columnCount + column];
        return new Tensor(new int[]{1, columnCount, rowCount}, output);
    }

    /** A tensor of 3 dimensions times a matrix. */
    private static Tensor matrixProduct(Tensor x, Tensor matrix, ArrayPool arrayPool) {
        int rowCount = x.shape()[1], innerSize = x.shape()[2], columnCount = matrix.shape()[1];
        float[] output = arrayPool.take(rowCount * columnCount);
        Arrays.fill(output, 0, rowCount * columnCount, 0);
        addMatrixProduct(x.data(), rowCount, innerSize, matrix.data(), 0, columnCount, output, 0,
                columnCount, columnCount);
        return new Tensor(new int[]{1, rowCount, columnCount}, output);
    }

    /** The first index of the largest of count values from from. The search goes by blocks of 4
     *  vectors: the largest value of each block, then the first block of the largest value. */
    static int largestIndex(float[] values, int from, int count) {
        int block = 4 * species.length(), largestBlockStart = 0;
        float largest = Float.NEGATIVE_INFINITY;
        float[] lanes = new float[species.length()];
        int index = 0;
        for (; vectorApiCompiled && index + block <= count; index += block) {
            FloatVector.fromArray(species, values, from + index)
                       .max(FloatVector.fromArray(species, values, from + index + species.length()))
                       .max(FloatVector.fromArray(species, values,
                               from + index + 2 * species.length()))
                       .max(FloatVector.fromArray(species, values,
                               from + index + 3 * species.length()))
                       .intoArray(lanes, 0);
            for (float lane : lanes)
                if (lane > largest) {
                    largest = lane;
                    largestBlockStart = index;
                }
        }
        for (int rest = index; rest < count; rest++)
            if (values[from + rest] > largest) {
                largest = values[from + rest];
                largestBlockStart = rest;
            }
        int largestIndex = largestBlockStart;
        while (values[from + largestIndex] != largest)
            largestIndex++;
        return largestIndex;
    }

    /** Reads the protocol buffer encoding of an ONNX file. */
    private static final class Reader {

        private final byte[] bytes;
        private int position;
        private final int end;

        Reader(byte[] bytes, int position, int end) {
            this.bytes = bytes;
            this.position = position;
            this.end = end;
        }

        Reader copy() {
            return new Reader(bytes, position, end);
        }

        boolean hasMore() {
            return position < end;
        }

        int tag() {
            return (int) varint();
        }

        long varint() {
            long value = 0;
            for (int shift = 0; ; shift += 7) {
                byte nextByte = bytes[position++];
                value |= (long) (nextByte & 0x7f) << shift;
                if (nextByte >= 0)
                    return value;
            }
        }

        float fixedFloat() {
            int bits = (bytes[position] & 0xff) | (bytes[position + 1] & 0xff) << 8 |
                       (bytes[position + 2] & 0xff) << 16 | (bytes[position + 3] & 0xff) << 24;
            position += 4;
            return Float.intBitsToFloat(bits);
        }

        long fixedLong() {
            long value = 0;
            for (int index = 7; index >= 0; index--)
                value = value << 8 | (bytes[position + index] & 0xff);
            position += 8;
            return value;
        }

        Reader message() {
            int length = (int) varint();
            Reader message = new Reader(bytes, position, position + length);
            position += length;
            return message;
        }

        String string() {
            int length = (int) varint();
            String string = new String(bytes, position, length, StandardCharsets.UTF_8);
            position += length;
            return string;
        }

        byte[] bytes() {
            int length = (int) varint();
            byte[] copy = Arrays.copyOfRange(bytes, position, position + length);
            position += length;
            return copy;
        }

        void skip(int wireType) {
            switch (wireType) {
                case 0 -> varint();
                case 1 -> position += 8;
                case 2 -> {
                    int length = (int) varint();
                    position += length;
                }
                case 5 -> position += 4;
                default -> throw new IllegalStateException("Wire type " + wireType);
            }
        }

    }

}
