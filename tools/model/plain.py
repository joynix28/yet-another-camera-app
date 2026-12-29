#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""MediaPipe's selfie model ends with an operation that only MediaPipe knows. It is an ordinary transposed convolution
with a bias: written as one, any TensorFlow Lite reads it. The numbers are not touched, and the result is compared.

    npm pack @mediapipe/selfie_segmentation && tar xzf mediapipe-selfie_segmentation-*.tgz
    pip install ai-edge-litert numpy
    python3 tools/model/plain.py package/selfie_segmentation.tflite app/src/main/assets/person.tflite
"""
import sys
import flatbuffers, numpy as np
from ai_edge_litert import schema_py_generated as S
from ai_edge_litert.interpreter import Interpreter

src, out = sys.argv[1:]
m = S.ModelT.InitFromObj(S.Model.GetRootAsModel(bytearray(open(src, "rb").read()), 0)); g = m.subgraphs[0]
for c in m.operatorCodes:
    if c.customCode: c.customCode = None; c.builtinCode = c.deprecatedBuiltinCode = S.BuiltinOperator.TRANSPOSE_CONV; c.version = 3; code = m.operatorCodes.index(c)
op = next(o for o in g.operators if o.opcodeIndex == code)
assert bytes(bytearray(op.customOptions)) == b"\x01\0\0\0\x02\0\0\0\x02\0\0\0" # same padding, two by two
b = S.BufferT(); b.data = np.array(g.tensors[op.outputs[0]].shape, np.int32).view(np.uint8); m.buffers.append(b)
t = S.TensorT(); t.shape = [4]; t.type = S.TensorType.INT32; t.buffer = len(m.buffers) - 1; t.name = b"segment/shape"; g.tensors.append(t)
x, w, bias = op.inputs; op.inputs = [len(g.tensors) - 1, w, x, bias]; op.customOptions = None
o = S.TransposeConvOptionsT(); o.padding = S.Padding.SAME; o.strideW = o.strideH = 2; op.builtinOptionsType = S.BuiltinOptions.TransposeConvOptions; op.builtinOptions = o
f = flatbuffers.Builder(1 << 20); f.Finish(m.Pack(f), b"TFL3"); open(out, "wb").write(f.Output())

def run(p, x):
    i = Interpreter(p); i.allocate_tensors(); i.set_tensor(i.get_input_details()[0]["index"], x); i.invoke(); return i.get_tensor(i.get_output_details()[0]["index"])
for seed in range(4):
    x = np.random.default_rng(seed).random((1, 256, 256, 3), np.float32); d = np.abs(run(src, x) - run(out, x)).max(); print("largest difference", d); assert d < 1e-3
