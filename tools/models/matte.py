#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes the networks that cut things out: people, hair included, from Robust Video Matting (Lin, Yang, Saleemi, Sengupta; GPL-3.0),
and whatever stands out of a picture, from U2-Net, the small one (Qin et al.; Apache 2.0).

    python3 tools/models/matte.py rvm_mobilenetv3_fp32.onnx u2netp.onnx app/src/main/assets        (needs onnx, onnxsim, onnx2tf, ai-edge-litert)

The first and last steps of the first one are left out: the picture comes at the right size, and the photo lab brings the answer back to the size of the photo.
It makes two files: the network for a square of 256 points, and the few numbers to change in it for one of 512, or its seven megabytes would be there twice.
"""
import collections, pathlib, struct, subprocess, sys, tempfile, zlib
import flatbuffers, numpy as np, onnx
from onnx import shape_inference, utils
from ai_edge_litert import schema_py_generated as S

src, thing, out = map(pathlib.Path, sys.argv[1:4]); names = {"389": "picture", "754": "person"}
def plain(size, work):
    """The middle of the network, for one size."""
    p = work / f"m{size}.onnx"; utils.extract_model(str(src), str(p), ["389", "r1i", "r2i", "r3i", "r4i"], ["754", "r1o", "r2o", "r3o", "r4o"], check_model=False); m = onnx.load(p)
    shape = {"389": (3, 1), "754": (1, 1), "r1": (16, 2), "r2": (20, 4), "r3": (40, 8), "r4": (64, 16)}
    for t in [*m.graph.input, *m.graph.output]:
        c, k = shape.get(t.name) or shape[t.name[:2]]; d = t.type.tensor_type.shape.dim; del d[:]
        for v in (1, c, size // k, size // k): d.add().dim_value = v
    del m.graph.value_info[:]
    for n in m.graph.node:
        for l in (n.input, n.output):
            for i, x in enumerate(l): l[i] = names.get(x, x)
    for t in [*m.graph.input, *m.graph.output]: t.name = names.get(t.name, t.name)
    onnx.save(m, p); subprocess.run([sys.executable, "-m", "onnxsim", p, p], check=True, stdout=subprocess.DEVNULL); m = shape_inference.infer_shapes(onnx.load(p)); shapes = {v.name: [d.dim_value for d in v.type.tensor_type.shape.dim] for v in [*m.graph.value_info, *m.graph.input, *m.graph.output]}
    for n in [n for n in m.graph.node if n.op_type == "Slice"]: # it only cut what an odd size had too much
        assert shapes[n.input[0]] == shapes[n.output[0]]; [x.input.__setitem__(i, n.input[0]) for x in m.graph.node for i, q in enumerate(x.input) if q == n.output[0]]; m.graph.node.remove(n)
    onnx.checker.check_model(m); onnx.save(m, p); return light(p, work)
def light(p, work):
    """The same for TensorFlow Lite."""
    subprocess.run([str(pathlib.Path(sys.executable).with_name("onnx2tf")), "-i", p, "-o", work / p.stem, "-tb", "flatbuffer_direct"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); return (work / p.stem / f"{p.stem}_float32.tflite").read_bytes()
def tidy(b):
    """The converter turns some parts on their side and back again: everything is kept the same way round. Then its weights take half the room."""
    m = S.ModelT.InitFromPackedBuf(b, 0); g = m.subgraphs[0]; code = lambda o: max(m.operatorCodes[o.opcodeIndex].builtinCode, m.operatorCodes[o.opcodeIndex].deprecatedBuiltinCode); B = S.BuiltinOperator
    def const(t): return np.frombuffer(np.asarray(m.buffers[g.tensors[t].buffer].data, np.uint8).tobytes(), np.int32)
    side, same, keep = set(), {}, []
    def real(t):
        while t in same: t = same[t]
        return t
    for o in g.operators:
        i, r, k = [int(x) for x in o.inputs], [int(x) for x in o.outputs], code(o)
        if k == B.TRANSPOSE and list(const(i[1])) == [0, 3, 1, 2]: side.add(r[0]); same[r[0]] = i[0]; continue
        if k == B.TRANSPOSE and i[0] in side: assert list(const(i[1])) == [0, 2, 3, 1]; same[r[0]] = i[0]; continue
        if k == B.RESHAPE and list(g.tensors[r[0]].shape)[2:] == [1, 1] and list(g.tensors[i[0]].shape)[1:3] == [1, 1]: side.add(r[0]); same[r[0]] = i[0]; continue
        if any(x in side for x in i):
            side.update(r); assert k in (B.RELU, B.MUL, B.SLICE, B.CONCATENATION, B.LOGISTIC, B.SUB, B.TANH, B.ADD), k
            if k == B.CONCATENATION: assert o.builtinOptions.axis == 1; o.builtinOptions.axis = 3
            if k == B.SLICE:
                for t in i[1:]: v = const(t); w = S.BufferT(); w.data = np.frombuffer(v[[0, 2, 3, 1]].tobytes(), np.uint8); m.buffers.append(w); g.tensors[t].buffer = len(m.buffers) - 1
        keep.append(o)
    for t in side - set(same): v = list(g.tensors[t].shape); g.tensors[t].shape = [v[0], v[2], v[3], v[1]] if len(v) == 4 else v
    # Every size is written in full: one left open, and the phone gives up the fast way for the whole network.
    for t in g.tensors: t.shapeSignature = None
    for o in keep:
        if code(o) == B.SLICE: w = S.BufferT(); w.data = np.frombuffer(np.array([int(x) for x in g.tensors[int(o.outputs[0])].shape], np.int32).tobytes(), np.uint8); m.buffers.append(w); g.tensors[int(o.inputs[2])].buffer = len(m.buffers) - 1
    for o in keep: o.inputs = [real(int(x)) for x in o.inputs]
    g.outputs = [real(int(t)) for t in g.outputs]; g.operators = keep; made = {int(t): o for o in keep for t in o.outputs}; uses = collections.Counter(int(t) for o in keep for t in o.inputs)
    for o in [o for o in keep if code(o) == B.RELU]: # done by the step before, at once
        c = made[int(o.inputs[0])]
        if code(c) == B.CONV_2D and uses[int(o.inputs[0])] == 1 and c.builtinOptions.fusedActivationFunction == 0: c.builtinOptions.fusedActivationFunction = S.ActivationFunctionType.RELU; c.outputs = o.outputs; keep.remove(o)
    print(len(keep), "operations")
    d = S.OperatorCodeT(); d.builtinCode = d.deprecatedBuiltinCode = S.BuiltinOperator.DEQUANTIZE; d.version = 3; m.operatorCodes.append(d); first = []
    for t in list(g.tensors):
        a = m.buffers[t.buffer].data
        if t.type != S.TensorType.FLOAT32 or a is None or len(a) < 256: continue
        w = S.BufferT(); w.data = np.frombuffer(np.asarray(a, np.uint8).tobytes(), np.float32).astype(np.float16).tobytes(); w.data = np.frombuffer(w.data, np.uint8); m.buffers.append(w); h = S.TensorT(); h.shape, h.type, h.buffer, h.name = t.shape, S.TensorType.FLOAT16, len(m.buffers) - 1, t.name + b"_half"; g.tensors.append(h); o = S.OperatorT(); o.opcodeIndex, o.inputs, o.outputs = len(m.operatorCodes) - 1, [len(g.tensors) - 1], [g.tensors.index(t)]; first.append(o); t.buffer = 0
    g.operators = first + g.operators; live = sorted({int(x) for o in g.operators for l in (o.inputs, o.outputs) for x in l if x >= 0} | {int(x) for l in (g.inputs, g.outputs) for x in l}); at = {t: i for i, t in enumerate(live)}; g.tensors = [g.tensors[t] for t in live]; g.inputs, g.outputs = [at[int(x)] for x in g.inputs], [at[int(x)] for x in g.outputs]
    for o in g.operators: o.inputs, o.outputs = [at.get(int(x), -1) for x in o.inputs], [at[int(x)] for x in o.outputs]
    used = sorted({t.buffer for t in g.tensors} | {0}); new = {b: i for i, b in enumerate(used)}; m.buffers = [m.buffers[b] for b in used]
    for t in g.tensors: t.buffer = new[t.buffer]
    m.metadata = m.metadataBuffer = m.signatureDefs = None; b = flatbuffers.Builder(1 << 24); b.Finish(m.Pack(b), b"TFL3"); return bytes(b.Output())

with tempfile.TemporaryDirectory() as w:
    w = pathlib.Path(w); small, large = (tidy(plain(s, w)) for s in (256, 512))
    utils.extract_model(str(thing), str(w / "thing.onnx"), ["input.1"], ["1959"], check_model=False); subprocess.run([sys.executable, "-m", "onnxsim", w / "thing.onnx", w / "thing.onnx", "--overwrite-input-shape", "input.1:1,3,320,320"], check=True, stdout=subprocess.DEVNULL); (out / "thing.tflite").write_bytes(tidy(light(w / "thing.onnx", w)))
assert len(small) == len(large); a, b = np.frombuffer(small[:len(small) // 4 * 4], "<i4"), np.frombuffer(large[:len(large) // 4 * 4], "<i4"); d = np.nonzero(a != b)[0]
(out / "matte.tflite").write_bytes(small); (out / "matte.512").write_bytes(zlib.compress(struct.pack("<i", len(d)) + (d * 4).astype("<i4").tobytes() + b[d].astype("<i4").tobytes(), 9)); print(len(small), len(d), "numbers changed", (out / "matte.512").stat().st_size)
