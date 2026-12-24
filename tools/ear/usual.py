# How people talk to a phone, as three words in a row and how usual the last one is. Learned from the made up sentences that
# also teach the model which understands them. python usual.py [sentences] [seed] -> usual.bin
import os, sys, re, math, struct, collections, random
from multiprocessing import Pool
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, '..', 'mind'))
WORDS = 'zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen'.split(); TENS = '_ _ twenty thirty forty fifty sixty seventy eighty ninety'.split()
def number(n): return WORDS[n] if n < 20 else TENS[n // 10] + ('' if n % 10 == 0 else ' ' + WORDS[n % 10]) if n < 100 else str(n)
def plain(s): return re.sub(r'[^a-z0-9 ]', ' ', s.lower().replace("'", '')).split()
def some(a):
    n, seed = a; import sentences as S; S.HEAR = {}; S.slip = lambda x: x; random.seed(seed); one, two, three = (collections.Counter() for _ in range(3)); two_ = collections.Counter(); three_ = collections.Counter()
    for _ in range(n):
        w = [x[0] for x in S.sentence()]; w = plain(' '.join(w))
        if random.random() < .5: w = ' '.join(number(int(x)) if x.isdigit() and int(x) < 100 else x for x in w).split()
        if random.random() < .12: w = random.choice(['can you', 'could you', 'please', 'hey tara', 'tara', 'okay', 'now']).split() + w
        # People think while they talk.
        if random.random() < .1: w.insert(random.choice([0, 0, random.randint(0, len(w))]), random.choice(['um', 'um', 'uh', 'so', 'okay', 'actually', 'hey']))
        w = ['', '<'] + w + ['>']
        for i in range(2, len(w)): one[w[i]] += 1; two[(w[i-1], w[i])] += 1; two_[w[i-1]] += 1; three[(w[i-2], w[i-1], w[i])] += 1; three_[(w[i-2], w[i-1])] += 1
    return one, two, three, two_, three_
def mix(h, s):
    for c in s: h = ((h ^ ord(c)) * 16777619) & 0xffffffff
    return ((h ^ 31) * 16777619) & 0xffffffff
if __name__ == '__main__':
    n = int(sys.argv[1]) if len(sys.argv) > 1 else 200000; seed = int(sys.argv[2]) if len(sys.argv) > 2 else 1
    with Pool(4) as p: r = p.map(some, [(n // 8, seed * 100 + i) for i in range(8)])
    one, two, three, two_, three_ = (sum((x[i] for x in r), collections.Counter()) for i in range(5)); every = sum(one.values()); least = max(3, n // 40000)
    g = lambda p: max(0., min(10.5, math.log(20000 * p))); out = {}
    for w, c in one.items():
        if c >= least: out[mix(17, w)] = g(c / every)
    for (a, w), c in two.items():
        if c >= least: out[mix(mix(17, w), a)] = g((c - .5) / two_[a])
    for (a, b, w), c in three.items():
        if c >= least:
            x = g((c - .7) / three_[(a, b)]); y = out.get(mix(mix(17, w), b), 0) * .85
            if abs(x - y) > .6: out[mix(mix(mix(17, w), b), a)] = x
    s = lambda k: k - (1 << 32) if k >= 1 << 31 else k; rows = sorted((s(k), max(1, min(127, round(v * 12)))) for k, v in out.items() if v > .05)
    with open(os.path.join(HERE, 'usual.bin'), 'wb') as f: f.write(struct.pack('>ii', 0x48414231, len(rows))); f.write(b''.join(struct.pack('>i', k) for k, _ in rows)); f.write(bytes(v for _, v in rows))
    print(len(one), 'words,', len(rows), 'habits,', os.path.getsize(os.path.join(HERE, 'usual.bin')), 'bytes'); print([(w, round(g(c / two_['the']), 1)) for (a, w), c in two.most_common(3000) if a == 'the'][:12])
