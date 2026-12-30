#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Cuts MediaPipe's precise face model into four plain ones.

"face_landmark_with_attention.tflite" (Apache 2.0, in the mediapipe wheel) finds 478 points, but stops at three operations that only MediaPipe knows.
They are simple: where to look for the lips and the eyes, cut that out of a middle layer, bring the points back. Faces.kt does them by hand, and what
stands between them runs on TensorFlow Lite as it is.

    python3 tools/models/face.py face_landmark_with_attention.tflite app/src/main/assets
"""
import pathlib, sys
import flatbuffers
from ai_edge_litert import schema_py_generated as S

src, out = pathlib.Path(sys.argv[1]).read_bytes(), pathlib.Path(sys.argv[2])
def number(m, g, name): return next(i for i, t in enumerate(g.tensors) if t.name.decode() == name)
def cut(inputs, outputs, file):
    """What lies between these tensors, and nothing else."""
    m = S.ModelT.InitFromPackedBuf(src, 0); g = m.subgraphs[0]; ins = [number(m, g, n) for n in inputs]; outs = [number(m, g, n) for n in outputs]
    made = {int(t): n for n, o in enumerate(g.operators) for t in o.outputs}; todo, ops, used = list(outs), set(), set()
    while todo:
        t = int(todo.pop())
        if t < 0 or t in used: continue
        used.add(t)
        if t in ins or t not in made: continue
        n = made[t]; ops.add(n); used.update(int(x) for x in g.operators[n].outputs); todo += [int(x) for x in g.operators[n].inputs]
    keep = sorted(used); new = {t: i for i, t in enumerate(keep)}; buffers = [m.buffers[0]]; codes, code = [], {}
    tensors = []
    for t in keep:
        x = g.tensors[t]; b = m.buffers[x.buffer]
        if b.data is not None and len(b.data): buffers.append(b); x.buffer = len(buffers) - 1
        else: x.buffer = 0
        tensors.append(x)
    operators = []
    for n in sorted(ops):
        o = g.operators[n]; o.inputs = [new.get(int(i), -1) for i in o.inputs]; o.outputs = [new[int(i)] for i in o.outputs]
        if o.opcodeIndex not in code: code[o.opcodeIndex] = len(codes); codes.append(m.operatorCodes[o.opcodeIndex])
        o.opcodeIndex = code[o.opcodeIndex]; operators.append(o)
    assert all(c.customCode is None for c in codes), [c.customCode for c in codes]
    g.tensors, g.operators, g.inputs, g.outputs = tensors, operators, [new[i] for i in ins], [new[i] for i in outs]
    m.buffers, m.operatorCodes, m.metadata, m.metadataBuffer, m.signatureDefs = buffers, codes, None, None, None
    b = flatbuffers.Builder(1 << 20); b.Finish(m.Pack(b), b"TFL3"); (out / file).write_bytes(bytes(b.Output())); print(file, len(b.Output()), len(operators), "operations")

cut(["input_1"], ["output_mesh_identity", "p_re_lu_3", "conv_faceflag"], "face.tflite")
cut(["transform_tensor_bilinear_v2"], ["reshape_1"], "lips.tflite")
cut(["transform_tensor_bilinear_v2_1"], ["reshape_3", "reshape_4"], "eye_left.tflite")
cut(["transform_tensor_bilinear_v2_2"], ["reshape_6", "reshape_7"], "eye_right.tflite")
