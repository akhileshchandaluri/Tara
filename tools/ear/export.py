# Writes the two small parts of the speech model as one file that Tara reads herself.
# python export.py FOLDER_OF_THE_UNPACKED_MODEL  ->  ear.bin, which belongs in engine/src/main/resources
import struct, sys, numpy as np
from pathlib import Path

# Reads what is inside an ONNX file without any extra package.
def varint(b, i):
    v = s = 0
    while True:
        c = b[i]; i += 1; v |= (c & 127) << s; s += 7
        if not c & 128: return v, i
def parse(b):
    i = 0; out = []
    while i < len(b):
        k, i = varint(b, i); f, w = k >> 3, k & 7
        if w == 0: v, i = varint(b, i)
        elif w == 1: v = b[i:i+8]; i += 8
        elif w == 5: v = b[i:i+4]; i += 4
        else: n, i = varint(b, i); v = b[i:i+n]; i += n
        out.append((f, v))
    return out
T = {1: '<f4', 2: 'u1', 3: 'i1', 6: '<i4', 7: '<i8', 9: 'u1', 10: '<f2', 11: '<f8'}
def model(path):
    g = next(v for f, v in parse(open(path, 'rb').read()) if f == 7); nodes = []; init = {}
    for f, v in parse(g):
        if f == 1:
            n = parse(v); at = {}
            for ff, vv in n:
                if ff == 5:
                    a = parse(vv); d = {}
                    for x, y in a: d.setdefault(x, []).append(y)
                    at[d[1][0].decode()] = d.get(8, d.get(3, d.get(2, d.get(5, [None]))))
            nodes.append((next(vv.decode() for ff, vv in n if ff == 4), [vv.decode() for ff, vv in n if ff == 1], [vv.decode() for ff, vv in n if ff == 2], at))
        elif f == 5:
            t = parse(v); dims = []; raw = None; name = ''; ty = 1; fd = []; iv = []
            for ff, vv in t:
                if ff == 1:
                    if isinstance(vv, int): dims.append(vv)
                    else:
                        j = 0
                        while j < len(vv): q, j = varint(vv, j); dims.append(q)
                elif ff == 2: ty = vv
                elif ff == 8: name = vv.decode()
                elif ff == 9: raw = vv
                elif ff == 4: fd.append(vv)
                elif ff in (5, 7):
                    if isinstance(vv, int): iv.append(vv)
                    else:
                        j = 0
                        while j < len(vv): q, j = varint(vv, j); iv.append(q)
            init[name] = (np.frombuffer(raw, dtype=T[ty]) if raw is not None else np.array(iv, dtype=np.int64).astype(T[ty]) if iv else np.frombuffer(b''.join(fd), dtype='<f4')).reshape(dims)
    return nodes, init

H = Path(__file__).parent; D = Path(sys.argv[1])
_, d = model(str(D / 'decoder.onnx')); _, j = model(str(D / 'joiner.onnx')); T = [l.rsplit(' ', 1)[0] for l in open(D / 'tokens.txt', encoding='utf8').read().split('\n') if l.strip()][:650]
def real(w, n): return (w[n + '_quantized'].astype(np.float32) - float(w[n + '_zero_point'])) * float(w[n + '_scale'])
emb, conv, proj, pb = real(d, 'decoder.embedding.weight'), d['decoder.conv.weight'], real(d, 'decoder_proj.weight'), d['decoder_proj.bias']; out, ob = real(j, 'output_linear.weight'), j['output_linear.bias']
def pack(a):
    # Eight bits for each number, and one scale for each row, which is finer than what they came in.
    a = a.astype(np.float32); s = np.abs(a).max(1) / 127 + 1e-12; return s.astype('>f4').tobytes() + np.round(a / s[:, None]).astype(np.int8).tobytes()
f = open(H / 'ear.bin', 'wb'); f.write(struct.pack('>iiii', 0x45415231, len(T), 512, 80))
for t in T: b = t.encode(); f.write(struct.pack('>H', len(b)) + b)
f.write(pack(emb)); f.write(pack(conv.reshape(512, 8))); f.write(pack(proj.T)); f.write(pb.astype('>f4').tobytes()); f.write(pack(out.T)); f.write(ob.astype('>f4').tobytes()); f.close(); print('ear.bin', (H / 'ear.bin').stat().st_size)
if __name__ == '__main__':
    import onnxruntime as ort
    s = ort.InferenceSession(str(D / 'decoder.onnx'), providers=['CPUExecutionProvider']); y = np.array([[0, 0], [5, 77], [300, 12]], dtype=np.int64); e = emb[y] * (y >= 0)[..., None]
    c = np.stack([np.maximum(0, sum(conv[:, g, k] * e[:, k, (np.arange(512) // 4) * 4 + g] for g in range(4) for k in range(2)))])[0]; print('same as the model:', np.abs(c @ proj + pb - s.run(None, {'y': y})[0]).max())
