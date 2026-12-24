# Runs the big part of the speech model over the test set, the way the phone does: in pieces that begin with the voice, with silence after the last word.
# python enc.py FOLDER_OF_THE_UNPACKED_MODEL  ->  set/inner0, which Listen.kt in the engine's tests reads
import sys, struct, numpy as np, soundfile as sf, onnxruntime as ort
from pathlib import Path
SR = 16000; H = Path(__file__).parent; S = H / 'set'; o = ort.SessionOptions(); o.intra_op_num_threads = 4
net = ort.InferenceSession(str(Path(sys.argv[1]) / 'encoder.onnx'), o, providers=['CPUExecutionProvider']); names = [x.name for x in net.get_outputs()]
def fbank(x):
    n = (len(x) + 80) // 160; idx = np.arange(400)[None] + (np.arange(n) * 160 + 80 - 200)[:, None]; idx = np.where(idx < 0, -idx - 1, idx); idx = np.where(idx >= len(x), 2 * len(x) - 1 - idx, idx); f = x[idx]
    f = f - f.mean(1, keepdims=True); f = np.concatenate([f[:, :1] * .03, f[:, 1:] - .97 * f[:, :-1]], 1); w = (.5 - .5 * np.cos(2 * np.pi * np.arange(400) / 399)) ** .85; s = np.abs(np.fft.rfft(f * w, 512)) ** 2
    m = lambda h: 1127 * np.log(1 + h / 700); e = np.linspace(m(20), m(7600), 82); k = m(np.arange(257) * SR / 512); b = np.array([np.maximum(0, np.minimum((k - e[i]) / (e[i+1] - e[i]), (e[i+2] - k) / (e[i+2] - e[i+1]))) for i in range(80)])
    return np.log(np.maximum(s @ b.T, 1.2e-7)).astype(np.float32)
files = sorted((S / 'wav').glob('*.wav')); all_ = [sf.read(f)[0] for f in files]; pool = [a for a in all_[3:60:9]]; babble = sum(np.resize(a, 16000 * 12) for a in pool)
def room(x, rng, db, voices=False):
    n = np.cumsum(rng.standard_normal(len(x))); n -= np.convolve(n, np.ones(200) / 200, 'same'); n /= n.std() + 1e-9
    if voices: n = n * .5 + babble[:len(x)] / babble.std() * .85
    return x + n * np.sqrt(np.mean(x[np.abs(x) > .01] ** 2)) / 10 ** (db / 20)
def inner(x, lead):
    fb = np.concatenate([np.full((lead, 80), -15.94, dtype=np.float32), fbank(x), np.full((200, 80), -15.94, dtype=np.float32)]); st = {i.name: np.zeros([1 if isinstance(v, str) else v for v in i.shape], dtype=np.int64 if 'int64' in i.type else np.float32) for i in net.get_inputs() if i.name != 'x'}; p = 0; o = []
    while p < lead + len(x) / 160 + 14 and p + 141 <= len(fb):
        r = net.run(None, {'x': fb[None, p:p+141], **st}); p += 128; o.append(r[0][0])
        for m, v in zip(names[1:], r[1:]): st[m[4:]] = v
    return np.concatenate(o)
for n, (f, a) in enumerate(zip(files, all_)):
    on = np.where(np.abs(a) > .02)[0]; a = np.pad(a[max(0, on[0] - 640):], (0, max(0, 4200 - (len(a) - on[-1]))))
    for c, x in (('quiet', room(a, np.random.default_rng(n), 32)), ('noise', room(a, np.random.default_rng(n), 8, True))):
        for i, lead in enumerate((0,)):
            out = S / f'inner{i}'; out.mkdir(exist_ok=True); o = inner(x, int(lead)); (out / f'{f.stem}.{c}').write_bytes(struct.pack('<i', len(o)) + o.astype('<f2').tobytes())
