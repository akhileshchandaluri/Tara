# Writes a trained model the way Net.kt reads it, every weight rounded to one byte, and checks that it still judges the same.
# python save.py sense IN.pt OUT.bin [answers.txt]      python save.py finger IN.pt OUT.bin
import struct,sys,numpy as np,torch
import sense as T
what,src,dst=sys.argv[1:4]; z=torch.load(src,weights_only=False); H=384
def rnd(a): s=np.abs(a).max(1)/127; s[s==0]=1e-8; return s.astype(np.float32),np.clip(np.round(a/s[:,None]),-127,127).astype(np.int8)
def words(l): b=' '.join(l).encode('utf8'); out.extend(struct.pack('>i',len(b))+b)
def flt(a): out.extend(np.asarray(a,dtype='>f4').tobytes())
def dense(name):
    w=sd[name+'.weight'].numpy().T; s,q=rnd(w); out.extend(struct.pack('>ii',*w.shape)); flt(s); out.extend(q.tobytes()); flt(sd[name+'.bias'].numpy()); sd[name+'.weight']=torch.from_numpy((q.astype(np.float32)*s[:,None]).T.copy())
def norm(name): flt(sd[name+'.weight'].numpy()); flt(sd[name+'.bias'].numpy())
def stack(far):
    out.extend(struct.pack('>iii',12,z['layers'],far)); flt((sd['p.weight'][:far]+sd['t'][None]).numpy()); norm('n'); dense('x')
    for i in range(z['layers']):
        for n in('q','k','v','o'): dense(f'l.{i}.{n}')
        norm(f'l.{i}.n1'); dense(f'l.{i}.f1'); dense(f'l.{i}.f2'); norm(f'l.{i}.n2')
def table(): 
    inv={i:w for w,i in T.VOC.items()}; keep=z.get('keep') or list(range(30522)); words([inv[i] if ' ' not in inv[i] else '?' for i in keep]); out.extend(struct.pack('>i',H)); s,q=rnd(sd['e.weight'].numpy()[keep]); flt(s); out.extend(q.tobytes()); full=sd['e.weight'].clone(); full[keep]=torch.from_numpy(q.astype(np.float32)*s[:,None]); sd['e.weight']=full
if what=='sense':
    m=T.Mind(z['layers']); m.register_buffer('t',torch.zeros(H)); m.load_state_dict(z['m']); m.eval(); sd=m.state_dict(); out=bytearray(struct.pack('>i',0x54415232))
    words([k.upper() for k in z['kinds']]); words(['NONE']+[s.upper() for s in z['slots'][1:]]); table(); stack(64); dense('out')
else:
    import finger as F
    m=F.Finger(z['layers']); m.register_buffer('t',torch.zeros(H)); m.load_state_dict(z['m']); m.eval(); sd=m.state_dict(); out=bytearray(struct.pack('>i',0x54414631)); stack(368); dense('two'); dense('no')
open(dst,'wb').write(out); print('written',round(len(out)/1e6,2),'MB')
if what=='sense' and len(sys.argv)>4:
    if '--quick' not in sys.argv: print('before',T.judge(m)[0]); m.load_state_dict(sd); print('after ',T.judge(m)[0])
    m.load_state_dict(sd); m.eval(); N=T.NAMESET; T.NAMESET=set(); rows=[x[0] for x in T.held()][::3]+[x[2] for x in T.strangers()][::97]; r=T.run(m,rows); T.NAMESET=N
    open(sys.argv[4],'w',encoding='utf8').write(''.join(s+'\t'+' ; '.join(f'{k.upper()} {a}-{b} {p:.3f}' for k,p,a,b in x[1])+'\n' for s,x in zip(rows,r)))
