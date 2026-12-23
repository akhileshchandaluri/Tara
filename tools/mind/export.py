# Writes the trained model the way Sense.kt reads it, and checks that the rounded numbers still judge the same.
import struct,sys,numpy as np,torch
import train as T
m=T.Mind(); m.load_state_dict(torch.load(sys.argv[1] if len(sys.argv)>1 else 'mind.pt')); m.eval(); sd=m.state_dict(); out=bytearray(struct.pack('>i',0x54415241))
def grid(a):
    a=a.numpy(); s=np.abs(a).max(1)/127; s[s==0]=1e-8; q=np.clip(np.round(a/s[:,None]),-127,127).astype(np.int8); out.extend(struct.pack('>ii',*a.shape)); out.extend(s.astype('>f4').tobytes()); out.extend(q.tobytes()); return torch.from_numpy(q.astype(np.float32)*s[:,None].astype(np.float32))
def flt(a): out.extend(a.numpy().astype('>f4').tobytes())
v=np.load('vec.npz'); w=' '.join(v['words']).encode(); out+=struct.pack('>i',len(w))+w+struct.pack('>if',v['q'].shape[1],float(v['scale']))+v['q'].tobytes()
sd['g.weight']=grid(sd['g.weight']); sd['i.weight']=grid(sd['i.weight']); flt(sd['i.bias'])
for l in (0,1):
    for r in ('','_reverse'):
        for k in ('weight_ih','weight_hh'): n=f'r.{k}_l{l}{r}'; sd[n]=grid(sd[n])
        for k in ('bias_ih','bias_hh'): flt(sd[f'r.{k}_l{l}{r}'])
sd['o.weight']=grid(sd['o.weight']); flt(sd['o.bias'])
import os; p='../../engine/src/main/resources/sense.bin'; os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'wb').write(out); print('written',round(len(out)/1e6,2),'MB')
m.load_state_dict(sd); d,t=T.held(); a=T.judge(m,d); b=T.judge(m,t); print('after rounding: tuned on',a[1],'of',a[2],'| never looked at',b[1],'of',b[2])
m.eval()
# a few answers to compare with the phone's own arithmetic
with open('../../engine/src/test/resources/same.txt','w',encoding='utf8') as f, torch.no_grad():
    for s,_ in d[:40]+t[:40]:
        ws=[x[0] for x in T.fold([(w,'I') for w in s.split()])]; V,G,K,_,L=T.collate([(T.feats(ws,T.appflags(ws),[0]*len(ws),[0]*len(ws)),[1]*len(ws),[0]*len(ws),[0]*len(ws))]); segs,sl=T.decode(m(V,G,K,L)[0]); f.write(s+'\t'+' ; '.join(f'{k.upper()} {a}-{b} {p:.3f}' for k,p,a,b in segs)+'\n')
open('../../engine/src/test/resources/appnames.txt','w',encoding='utf8').write('\n'.join(' '.join(a) for a in T.APPW))
