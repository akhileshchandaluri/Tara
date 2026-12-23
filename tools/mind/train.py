import random,re,sys,time,math,numpy as np,torch,torch.nn as nn,torch.nn.functional as F
import words as W, gen
CUT=['O','B','I']; KIND=['selfie','photo','video','fetch','edit','post','give','keep','open','find','play','get','call','do','ask','pause','resume','stop','change']; SLOT=['O','app','who','text','thing','place','when','like']
_v=np.load('vec.npz'); VOC={w:i for i,w in enumerate(_v['words'])}; Q=_v['q'].astype(np.float32)*float(_v['scale'])
BUCK=4096; NG=14
def fnv(s):
    h=0x811c9dc5
    for c in s: h=((h^ord(c))*0x01000193)&0xffffffff
    return h
_c={}
def grams(w):
    g=_c.get(w)
    if g is None:
        x='<'+w+'>'; a=[x]+[x[i:i+3] for i in range(len(x)-2)]+[x[i:i+4] for i in range(len(x)-3)]
        g=[fnv(s)%BUCK+1 for s in a][:NG]; g=g+[0]*(NG-len(g)); _c[w]=g
    return g
NUMS=set('one two three four five six seven eight nine ten eleven twelve dozen half ek do teen char paanch'.split())
APPW=[a.split() for a in sorted(set(a.replace("what's app",'whatsapp').replace('whats app','whatsapp').replace('linked in','linkedin').replace('snap chat','snapchat').replace('you tube','youtube').replace('play store','playstore') for a in W.APPS+W.SOCIAL+W.TALK+W.SHOP+W.TUNES),key=lambda a:-len(a.split()))]; ONE={a[0] for a in APPW if len(a)==1}; MANY={}
for a in APPW:
    if len(a)>1: MANY.setdefault(a[0],[]).append(a)
NAMESET=set(n for x in W.NAMES for n in x.split() if n not in('from','college'))
def appflags(ws):
    f=[0]*len(ws); i=0
    while i<len(ws):
        m=next((a for a in MANY.get(ws[i],[]) if ws[i:i+len(a)]==a),None)
        if m:
            for j in range(len(m)): f[i+j]=1
            i+=len(m); continue
        if ws[i] in ONE: f[i]=1
        i+=1
    return f
def feats(ws,app,who,comma):
    v=[VOC.get(w,-1) for w in ws]; return v,[grams(w) for w in ws],[[a,h,float(w in NUMS or w[0].isdigit()),c] for a,h,w,c in zip(app,who,ws,comma)]
CONTR=set('whats whos wheres its lets thats hows whens theres heres todays'.split())
JOINS={('wi','fi'):'wifi',('e','mail'):'email',('you','tube'):'youtube',('flash','light'):'flashlight',('torch','light'):'torch',('blue','tooth'):'bluetooth',('stop','watch'):'stopwatch',('head','phones'):'headphones',('ear','phones'):'earphones',('screen','shot'):'screenshot',('whats','app'):'whatsapp',('hot','spot'):'hotspot',('snap','chat'):'snapchat',('insta','gram'):'instagram',('face','book'):'facebook',('play','store'):'playstore',('un','mute'):'unmute',('wall','paper'):'wallpaper',('tele','gram'):'telegram',('g','mail'):'gmail',('linked','in'):'linkedin',('note','pad'):'notepad'}
def low(w):
    w=w.lower().replace('’',"'"); r=w.replace("'",'')
    return r[:-1] if w.endswith("'s") and r not in CONTR and len(r)>1 else r
def fold(t):
    out=[]
    for x in t:
        w=low(x[0])
        if not w: continue
        if out and (out[-1][0],w) in JOINS and x[1]!='B' and not (len(x)>4 and x[4]): out[-1]=(JOINS[(out[-1][0],w)],)+tuple(out[-1][1:]); continue
        out.append((w,)+tuple(x[1:]))
    return out
KM={'Open':'open','Search':'find','Play':'play','Call':'call','Message':'give','Reply':'give','Mail':'give','Ask':'ask','Answer':'ask','Tell':'ask','Convert':'ask','Weather':'ask','Agenda':'ask'}
def bank():
    out=[]
    for l in open('../../engine/src/test/resources/phrases.txt',encoding='utf8'):
        if ' => ' not in l or ' ; ' in l: continue
        s,a=l.strip().split(' => ',1); k=re.match(r'\w+',a); ws=re.findall(r"[a-z0-9'.:%]+",s.lower()); ws=[x[0] for x in fold([(w.strip(".:'"),'I') for w in ws])]
        if not k or not ws or len(ws)>18: continue
        k=k.group()
        if k in('ASKS','Yours','Self','Link'): continue
        if k=='Camera': kk='selfie' if 'SELFIE' in a else 'video' if 'VIDEO' in a else 'photo' if 'PHOTO' in a else 'do'
        else: kk=KM.get(k,'do')
        out.append((ws,kk))
    return out
def make(n,seed):
    random.seed(seed); BK=bank(); X=[]
    for _ in range(n):
        if random.random()<.07:
            ws,k=random.choice(BK); app=appflags(ws); X.append((feats(ws,app,[0]*len(ws),[0]*len(ws)),[1]+[2]*(len(ws)-1),[KIND.index(k)]*len(ws),[-100]*len(ws))); continue
        t=fold(gen.sentence()); ws=[x[0] for x in t]; 
        if not ws or len(ws)>44: continue
        ap=appflags(ws); know=random.random()<.75
        app=[int((s=='app' and random.random()<.95) or (a and random.random()<.7)) for a,(w,c,k,s,m) in zip(ap,t)]
        who=[int(know and (w in NAMESET and random.random()<.9 or random.random()<.008)) for w,c,k,s,m in t]
        X.append((feats(ws,app,who,[x[4] for x in t]),[CUT.index(x[1]) for x in t],[KIND.index(x[2]) if x[2] else -100 for x in t],[SLOT.index(x[3]) for x in t]))
    return X
def collate(X):
    X=sorted(X,key=lambda x:-len(x[1])); L=[len(x[1]) for x in X]; n=L[0]; B=len(X)
    V=np.zeros((B,n,48),np.float32); G=np.zeros((B,n,NG),np.int64); K=np.zeros((B,n,4),np.float32); Y=np.full((3,B,n),-100,np.int64)
    for i,((v,g,k),c,kd,s) in enumerate(X):
        m=len(c)
        for j,vi in enumerate(v):
            if vi>=0: V[i,j]=Q[vi]
        G[i,:m]=g; K[i,:m]=k; Y[0,i,:m]=c; Y[1,i,:m]=kd; Y[2,i,:m]=s
    return [torch.from_numpy(a) for a in (V,G,K,Y)]+[torch.tensor(L)]
class DS(torch.utils.data.IterableDataset):
    def __init__(s,steps,b,seed): s.steps,s.b,s.seed=steps,b,seed
    def __iter__(s):
        w=torch.utils.data.get_worker_info(); n=s.steps//w.num_workers
        for i in range(n):
            X=make(s.b*8,s.seed+w.id*100003+i) if i%8==0 else X
            yield collate(X[(i%8)::8])
class Mind(nn.Module):
    def __init__(s,h=72,g=32):
        super().__init__(); s.g=nn.Embedding(BUCK+1,g,padding_idx=0); s.i=nn.Linear(48+g+4,64); s.r=nn.GRU(64,h,2,batch_first=True,bidirectional=True,dropout=.15); s.o=nn.Linear(2*h,3+len(KIND)+len(SLOT))
    def forward(s,V,G,K,L):
        if s.training:
            V=V*(torch.rand(V.shape[:2]+(1,))>.12); 
        e=s.g(G); n=(G>0).sum(-1,keepdim=True).clamp(min=1); e=e.sum(2)/n
        if s.training: e=e*(torch.rand(e.shape[:2]+(1,))>.08)
        x=torch.tanh(s.i(torch.cat([V,e,K],-1))); p=nn.utils.rnn.pack_padded_sequence(x,L,batch_first=True); y,_=nn.utils.rnn.pad_packed_sequence(s.r(p)[0],batch_first=True); return s.o(y)
def decode(o):
    """[(kind, sureness, from, to)] and the slot of every word"""
    c=o[:,:3].log_softmax(-1); k=o[:,3:3+len(KIND)].log_softmax(-1); s=o[:,3+len(KIND):].softmax(-1); cut=c.argmax(-1).tolist(); segs=[]; cur=None
    for i,x in enumerate(cut):
        if x==1 or (x==2 and cur is None): cur=[i,i]; segs.append(cur)
        elif x==2: cur[1]=i
        else: cur=None
    out=[]
    for a,b in segs:
        m=k[a:b+1].mean(0); out.append((KIND[int(m.argmax())],float(m.max().exp()),a,b+1))
    return out,[SLOT[int(x)] for x in s.argmax(-1)]
def held():
    rows=[]
    for l in open('../../engine/src/test/resources/held.txt',encoding='utf8'):
        if '=>' not in l or l[0]=='#': continue
        s,a=l.strip().split(' => '); ks=[]
        for p in a.split(' ; '):
            h=p.split(' ',1); sl={}
            if len(h)>1:
                for m in re.finditer(r'(\w+)=(.*?)(?= \w+=|$)',h[1]): sl[m.group(1)]=m.group(2)
            ks.append((h[0],sl))
        rows.append((s,ks))
    random.Random(7).shuffle(rows); return rows[:len(rows)//2],rows[len(rows)//2:]
def norm(x): return ' '.join(w for w in x.split() if w not in('a','an','the','my','some','one','two','please','app'))
def judge(m,rows,show=False):
    m.eval(); ok=kinds=0; bad=[]
    with torch.no_grad():
        for s,want in rows:
            ws=[x[0] for x in fold([(w,'I') for w in s.split()])]; f=feats(ws,appflags(ws),[int(w in NAMESET) for w in ws],[0]*len(ws)); V,G,K,_,L=collate([(f,[1]*len(ws),[0]*len(ws),[0]*len(ws))]); o=m(V,G,K,L)[0]; segs,sl=decode(o)
            k=[x[0] for x in segs]==[x[0] for x in want]; kinds+=k; good=k
            if k:
                for (kk,_,a,b),(_,w) in zip(segs,want):
                    for n,v in w.items():
                        got=norm(' '.join(ws[i] for i in range(a,b) if sl[i]==n))
                        if got!=norm(' '.join(x[0] for x in fold([(q,'I') for q in v.split()]))): good=False
            ok+=good
            if show and not good: bad.append(s+'\n      '+' '.join((f'<{x[0]} {x[1]:.2f}> ' if i==x[2] else '')+ws[i]+('' if sl[i]=='O' else '/'+sl[i]) for i in range(len(ws)) for x in [next((x for x in segs if x[2]<=i<x[3]),('-',0,-1,-1))]))
    m.train(); return kinds,ok,len(rows),bad
if __name__=='__main__':
    steps=int(sys.argv[1]) if len(sys.argv)>1 else 1600; B=384; torch.set_num_threads(6); torch.manual_seed(1); m=Mind(); print('numbers in the model:',sum(p.numel() for p in m.parameters()))
    dev,test=held(); dl=torch.utils.data.DataLoader(DS(steps,B,1000),batch_size=None,num_workers=4,prefetch_factor=4); opt=torch.optim.AdamW(m.parameters(),lr=3e-3,weight_decay=.01); t=time.time(); al=0
    for i,(V,G,K,Y,L) in enumerate(dl):
        for g in opt.param_groups: g['lr']=3e-3*min(1,(i+1)/100)*(.5*(1+math.cos(math.pi*i/steps))*.97+.03)
        o=m(V,G,K,L); loss=F.cross_entropy(o[...,:3].transpose(1,2),Y[0],ignore_index=-100)+F.cross_entropy(o[...,3:3+len(KIND)].transpose(1,2),Y[1],ignore_index=-100,label_smoothing=.03)+F.cross_entropy(o[...,3+len(KIND):].transpose(1,2),Y[2],ignore_index=-100)
        opt.zero_grad(); loss.backward(); nn.utils.clip_grad_norm_(m.parameters(),1.); opt.step(); al=.98*al+.02*float(loss.detach())
        if (i+1)%200==0 or i+1==steps:
            a=judge(m,dev); b=judge(m,test); print(f'{i+1:5d} loss {al:.3f}  {time.time()-t:.0f} s   seen while tuning: steps {a[0]}/{a[2]} all {a[1]}/{a[2]}   never looked at: steps {b[0]}/{b[2]} all {b[1]}/{b[2]}',flush=True); torch.save(m.state_dict(),'mind.pt')
    print('\n'.join(judge(m,dev,True)[3]))
