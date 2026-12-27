"""
How much each reason counts when somebody says a word again and she looks for the place where it belongs (Mend.kt).

Nothing here is made up: it learns from sentences her ear really got wrong and others it got right, each with one word of it spoken once more in the same
voice, and heard by the same ear. First the engine writes down every place it can think of:

    java -cp ... dev.tara.engine.Mending EAR_FOLDER dump > both.tsv
    python mend.py both.tsv

It learns from the sentences of one set of voices and is measured on the other, both ways round. Then it prints the numbers for Mend.kt.
"""
import sys, numpy as np, torch
NAMES = 'far into usual more odd small nth other sense same fits heard'.split(); LETTERS = list(range(10)); SOUND = list(range(12))

def load(f):
    cases = {}
    for l in open(f, encoding='utf8'):
        p = l.rstrip('\n').split('\t')
        if len(p) > 20 and p[0][0] == '#': cases.setdefault((p[0], p[1]), []).append(p)
    return [(k[0][1:].startswith('set2'), k[1], np.array([[float(v) for v in p[3:15]] for p in r]), np.array([float(p[2]) for p in r]), r) for k, r in cases.items()]

def learn(cases, use, l2=.01):
    """The right place has to come out ahead of all the others."""
    w = torch.zeros(len(use), requires_grad=True, dtype=torch.float64); d = [(torch.tensor(x[:, use]), torch.tensor(y)) for _, _, x, y, _ in cases if y.any()]; o = torch.optim.LBFGS([w], lr=.5, max_iter=400)
    def step():
        o.zero_grad(); loss = l2 * (w ** 2).sum()
        for x, y in d: s = x @ w; loss = loss - (torch.logsumexp(s[y > 0], 0) - torch.logsumexp(s, 0)) / len(d)
        loss.backward(); return loss
    o.step(step); return w.detach().numpy()

def best(x, letters, sound):
    """As in Mend.kt: the sound is only asked where the letters leave room for doubt."""
    s = x[:, LETTERS] @ letters; o = np.argsort(-s); k = o[:1] if len(o) < 2 or s[o[0]] - s[o[1]] > 2 else o[:4]; return k[np.argmax(x[k][:, SOUND] @ sound)]
def about(c, i, sound): _, _, x, _, r = c; t = x[i]; return [*t, x[i][SOUND] @ sound, float(r[i][15]), float(r[i][16]), min(4., float(r[i][17]))]
ABOUT = NAMES + 'worth before own words'.split()

def believe(cases, letters, sound, l2=.02):
    """Whether it is a correction at all, and this the right place."""
    R, Y, W = [], [], []; some = sum(c[1] != 'stranger' for c in cases); other = max(1, len(cases) - some)
    for c in cases: i = best(c[2], letters, sound); R.append(about(c, i, sound)); Y.append(float(c[3][i] > 0)); W.append(1. if c[1] != 'stranger' else some / other)
    R, Y = np.array(R), np.array(Y); m, s = R.mean(0), R.std(0) + 1e-6; z, y, u = torch.tensor((R - m) / s), torch.tensor(Y), torch.tensor(W); w = torch.zeros(R.shape[1] + 1, requires_grad=True, dtype=torch.float64); o = torch.optim.LBFGS([w], lr=.5, max_iter=400)
    def step(): o.zero_grad(); loss = (u * torch.nn.functional.binary_cross_entropy_with_logits(z @ w[:-1] + w[-1], y, reduction='none')).mean() + l2 * (w[:-1] ** 2).sum(); loss.backward(); return loss
    o.step(step); w = w.detach().numpy(); return w[:-1] / s, w[-1] - (w[:-1] * m / s).sum()

every = load(sys.argv[1]); got = []
for half in (False, True):
    tr = [c for c in every if c[0] == half]; l, s = learn(tr, LETTERS), learn(tr, SOUND); a, b = believe(tr, l, s)
    for c in every:
        if c[0] != half: i = best(c[2], l, s); got.append((1 / (1 + np.exp(-(np.dot(a, about(c, i, s)) + b))), c[3][i] > 0, c[1], c[3].any()))
for lim in (.3, .4, .5, .6):
    print(f'believed from {lim}: ' + ', '.join(f'{w}: {sum(p > lim and ok for p, ok, k, _ in got if k == w)} right {sum(p > lim and not ok for p, ok, k, _ in got if k == w)} wrong of {sum(k == w for _, _, k, _ in got)}' for w in ('heard wrong', 'heard well', 'stranger')))
print('the right one was there at all:', {w: sum(t for _, _, k, t in got if k == w) for w in ('heard wrong', 'heard well')})
l, s = learn(every, LETTERS), learn(every, SOUND); a, b = believe(every, l, s); f = lambda v: ', '.join(f'{x:.2f}f' for x in v)
print('LETTERS', f(l), '\nSOUND  ', f(s), '\nSURE   ', f(a), '\n       ', round(float(b), 2), '\n', dict(zip(ABOUT, np.round(a, 2).tolist())))
