# Speaks the test sentences with Indian-accented English, using the voice maker that is already on this computer.
import re, sys, json, numpy as np, soundfile as sf
from pathlib import Path
from kokoro_onnx import Kokoro
import onnxruntime as ort
H = Path(__file__).parent; M = Path.home() / '.cache' / 'stickman-voice'; OUT = H / 'set' / 'wav'; OUT.mkdir(parents=True, exist_ok=True)
SAY = {'book my show': 'book my show', 'amb': 'A M B', 'pvr': 'P V R', 'rv': 'R V'}
def indian(p):
    # American sounds carry every written r, as people in India say them. Then the sounds themselves change.
    for a, b in [('t͡ʃ','ʧ'),('d͡ʒ','ʤ'),('tʃ','ʧ'),('dʒ','ʤ'),('ɾ','ʈ'),('t','ʈ'),('d','ɖ'),('θ','tʰ'),('ð','d'),('ɹ','ɾ'),('v','ʋ'),('w','ʋ'),('eɪ','eː'),('oʊ','oː'),('æ','ɛ'),('ɚ','əɾ'),('ɜː','əɾ'),('ɝ','əɾ'),('ʌ','ə'),('ɐ','ə'),('ᵻ','ɪ'),('ɔː','oː'),('ʒ','ʤ'),('ŋɡ','ŋɡ')]: p = p.replace(a, b)
    return p
CAST = [('hf_alpha', 1.0), ('hm_omega', 1.0), ('hf_beta', 1.05), ('hm_psi', .95)]
if __name__ == '__main__':
    o = ort.SessionOptions(); o.intra_op_num_threads = 6
    k = Kokoro.from_session(ort.InferenceSession(str(M / 'kokoro-v1.0.onnx'), o, providers=['CPUExecutionProvider']), str(M / 'voices-v1.0.bin'))
    rows = [l.rstrip('\n').split(' =>') for l in open(H / 'set' / 'says.txt', encoding='utf8') if l.strip()]
    part, parts = (int(sys.argv[1]), int(sys.argv[2])) if len(sys.argv) > 2 else (0, 1); list_ = []
    for i, (t, ctx) in enumerate(rows):
        for j in (0, 1):
            v, sp = CAST[(i + j * 1 + (i // 4)) % 4]; f = OUT / f'{i:03d}_{v}.wav'
            if i % parts != part or f.exists(): continue
            said = t
            for a, b in SAY.items(): said = re.sub(rf'\b{a}\b', b, said)
            p = indian(k.tokenizer.phonemize(said, 'en-us')); a, sr = k.create(p, voice=v, speed=sp, is_phonemes=True)
            on = np.where(np.abs(a) > .01)[0]; a = a[max(0, on[0] - 1200):on[-1] + 2400]
            # Down to what a phone's microphone gives the recogniser.
            from scipy.signal import resample_poly
            b = resample_poly(a, 2, 3); sf.write(f, (b / np.max(np.abs(b)) * .5).astype(np.float32), 16000, subtype='PCM_16')
    print('spoken', len(list(OUT.glob('*.wav'))))
