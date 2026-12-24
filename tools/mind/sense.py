# Teaches the first model: which wishes are in a sentence, and what each word stands for.
# python sense.py OUT.pt STEPS [from.pt]      environment: BATCH=64 LAYERS=6 THREADS=6 LR=2e-4 SEED=1000 EVERY=250 FREEZE=1 (leaves the table of words as it is)
import sys,time,math,random,re,json,glob,os,numpy as np,torch,torch.nn as nn,torch.nn.functional as F
from pathlib import Path
from tokenizers import Tokenizer
import sentences as S0, words as W
KINDS=S0.KINDS; SLOTS=S0.SLOTS; CUT=['O','B','I']; K,S=len(KINDS),len(SLOTS)
d=glob.glob(str(Path.home()/'.cache/huggingface/hub/models--sentence-transformers--all-MiniLM-L6-v2/snapshots/*'))[0]
TK=Tokenizer.from_file(d+'/tokenizer.json'); TK.no_padding(); TK.no_truncation(); VOC=TK.get_vocab(); CLS,SEP,UNK=VOC['[CLS]'],VOC['[SEP]'],VOC['[UNK]']
# The phone gets no use out of other alphabets: what is spoken arrives in Latin letters.
KEEP=[i for w,i in sorted(VOC.items(),key=lambda x:x[1]) if re.fullmatch(r'(##)?[a-z0-9]+',w) or w in('[PAD]','[UNK]','[CLS]','[SEP]') or len(w)==1 and (ord(w)<127 or w=='₹')]
NUMS=set('one two three four five six seven eight nine ten eleven twelve dozen half ek do teen char paanch'.split())
APPW=[a.split() for a in sorted(set(a.replace("what's app",'whatsapp').replace('whats app','whatsapp').replace('linked in','linkedin').replace('snap chat','snapchat').replace('you tube','youtube').replace('play store','playstore') for a in W.APPS+W.SOCIAL+W.TALK+W.SHOP+W.TUNES),key=lambda a:-len(a.split()))]; ONEA={a[0] for a in APPW if len(a)==1}; MANY={}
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
        if ws[i] in ONEA: f[i]=1
        i+=1
    return f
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
        if out and (out[-1][0],w) in JOINS and x[1]!='B' and not(len(x)>4 and x[4]): out[-1]=(JOINS[(out[-1][0],w)],)+tuple(out[-1][1:]); continue
        out.append((w,)+tuple(x[1:]))
    return out
_p={}
def pieces(w):
    """Greedy, longest first, exactly as the phone does it."""
    r=_p.get(w)
    if r is None:
        r=[]; i=0
        for part in re.findall(r"[a-z0-9]+|[^\sa-z0-9]",w):
            i=0
            while i<len(part):
                j=len(part)
                while j>i and (('##' if i else '')+part[i:j]) not in VOC: j-=1
                if j==i: r.append(UNK); break
                r.append(VOC[('##' if i else '')+part[i:j]]); i=j
        r=r[:6] or [UNK]; _p[w]=r
    return r
def enc(ws,app,who,comma):
    ids=[CLS]; at=[]; ex=[[0,0,0,0]]
    for w,a,h,m in zip(ws,app,who,comma):
        at.append(len(ids)); p=pieces(w); f=[a,h,float(w in NUMS or w[0].isdigit()),m]; ids+=p; ex+=[f]*len(p)
    ids.append(SEP); ex.append([0,0,0,0]); return ids,at,ex
def make(n,seed):
    random.seed(seed); out=[]
    for _ in range(n):
        t=fold(S0.sentence()); ws=[x[0] for x in t]
        if not ws or len(ws)>46: continue
        ap=appflags(ws); know=random.random()<.5
        app=[int((s=='app' and random.random()<.95) or (a and random.random()<.7)) for a,(w,c,k,s,m) in zip(ap,t)]
        who=[int(know and (w in NAMESET and random.random()<.9 or random.random()<.008)) for w,c,k,s,m in t]
        out.append((enc(ws,app,who,[x[4] for x in t]),[CUT.index(x[1]) for x in t],[KINDS.index(x[2]) if x[2] else -100 for x in t],[SLOTS.index(x[3]) for x in t]))
    return out
def collate(b):
    n=max(len(x[0][0]) for x in b); m=max(len(x[1]) for x in b); B=len(b)
    I=np.zeros((B,n),np.int64); A=np.zeros((B,n),np.float32); E=np.zeros((B,n,4),np.float32); T=np.zeros((B,m),np.int64); Y=np.full((3,B,m),-100,np.int64)
    for i,((ids,at,ex),c,k,s) in enumerate(b):
        I[i,:len(ids)]=ids; A[i,:len(ids)]=1; E[i,:len(ids)]=ex; T[i,:len(at)]=at; Y[0,i,:len(c)]=c; Y[1,i,:len(k)]=k; Y[2,i,:len(s)]=s
    return [torch.from_numpy(x) for x in(I,A,E,T,Y)]
class DS(torch.utils.data.IterableDataset):
    def __init__(s,steps,b,seed): s.steps,s.b,s.seed=steps,b,seed
    def __iter__(s):
        w=torch.utils.data.get_worker_info(); n=s.steps//w.num_workers+1; Q=[]
        for i in range(n):
            if not Q:
                x=make(s.b*12,s.seed+w.id*1000003+i); x.sort(key=lambda z:len(z[0][0])); Q=[x[j:j+s.b] for j in range(0,len(x)-s.b//2,s.b)]; random.shuffle(Q)
            yield collate(Q.pop())
class Layer(nn.Module):
    def __init__(s,h=384,f=1536,a=12):
        super().__init__(); s.q=nn.Linear(h,h); s.k=nn.Linear(h,h); s.v=nn.Linear(h,h); s.o=nn.Linear(h,h); s.n1=nn.LayerNorm(h,eps=1e-12); s.f1=nn.Linear(h,f); s.f2=nn.Linear(f,h); s.n2=nn.LayerNorm(h,eps=1e-12); s.a=a
    def forward(s,x,m,drop):
        B,T,H=x.shape; f=lambda y:y.view(B,T,s.a,H//s.a).transpose(1,2)
        y=F.scaled_dot_product_attention(f(s.q(x)),f(s.k(x)),f(s.v(x)),attn_mask=m,dropout_p=drop); y=s.o(y.transpose(1,2).reshape(B,T,H)); x=s.n1(x+F.dropout(y,drop))
        return s.n2(x+F.dropout(s.f2(F.gelu(s.f1(x))),drop))
class Mind(nn.Module):
    def __init__(s,layers=6):
        super().__init__(); s.e=nn.Embedding(30522,384); s.p=nn.Embedding(64,384); s.n=nn.LayerNorm(384,eps=1e-12); s.x=nn.Linear(4,384); s.l=nn.ModuleList(Layer() for _ in range(layers)); s.out=nn.Linear(384,3+K+S); nn.init.zeros_(s.x.weight); nn.init.zeros_(s.x.bias)
    def body(s,I,A,E):
        d=.1 if s.training else 0.; x=s.e(I)
        if s.training: x=x*(torch.rand(I.shape+(1,))>.04)
        x=F.dropout(s.n(x+s.p(torch.arange(I.shape[1]))[None]+s.t),d)+s.x(E); m=(A>0)[:,None,None,:]
        for l in s.l: x=l(x,m,d)
        return x
    def forward(s,I,A,E,T): x=s.body(I,A,E); return s.out(torch.gather(x,1,T[...,None].expand(-1,-1,384)))
def weights():
    """The numbers of all-MiniLM-L6-v2 (Apache 2.0), read straight out of its ONNX file. huggingface-cli download sentence-transformers/all-MiniLM-L6-v2 tokenizer.json onnx/model.onnx"""
    if os.path.exists('minilm.npz'): return np.load('minilm.npz')
    b=open(d+'/onnx/model.onnx','rb').read()
    def var(i):
        r=s=0
        while True:
            x=b[i]; i+=1; r|=(x&127)<<s; s+=7
            if x<128: return r,i
    def fields(i,e):
        while i<e:
            t,i=var(i); f,w=t>>3,t&7
            if w==0: v,i=var(i); yield f,w,v,None
            elif w==2: n,i=var(i); yield f,w,i,i+n; i+=n
            else: n=4 if w==5 else 8; yield f,w,i,i+n; i+=n
    T={}
    for f,w,a,e in fields(0,len(b)):
        if f!=7: continue
        for g,_,a2,e2 in fields(a,e):
            if g!=5: continue
            dims=[]; name=''; kind=0; raw=None
            for h,w3,a3,e3 in fields(a2,e2):
                if h==1 and w3==0: dims.append(a3)
                elif h==1:
                    i=a3
                    while i<e3: v,i=var(i); dims.append(v)
                elif h==2: kind=a3
                elif h==8: name=b[a3:e3].decode()
                elif h==9: raw=(a3,e3)
            if raw and kind==1: T[name.replace('/','|')]=np.frombuffer(b[raw[0]:raw[1]],np.float32).reshape(dims)
    np.savez('minilm.npz',**T); return np.load('minilm.npz')
def base(layers):
    z=weights(); m=Mind(layers); t=lambda k,tr=False: torch.from_numpy((z[k.replace('/','|')].T if tr else z[k.replace('/','|')]).copy())
    names=[k for k in z.files if k.startswith('onnx::MatMul')]; names.sort(key=lambda k:int(k.split('_')[1]))
    with torch.no_grad():
        m.e.weight.copy_(t('embeddings.word_embeddings.weight')); m.p.weight.copy_(t('embeddings.position_embeddings.weight')[:64]); m.n.weight.copy_(t('embeddings.LayerNorm.weight')); m.n.bias.copy_(t('embeddings.LayerNorm.bias')); m.register_buffer('t',t('embeddings.token_type_embeddings.weight')[0])
        for i,l in enumerate(m.l):
            q=f'encoder.layer.{i}.'; w=names[i*6:i*6+6]
            for part,wn,b in((l.q,w[0],'attention.self.query.bias'),(l.k,w[1],'attention.self.key.bias'),(l.v,w[2],'attention.self.value.bias'),(l.o,w[3],'attention.output.dense.bias'),(l.f1,w[4],'intermediate.dense.bias'),(l.f2,w[5],'output.dense.bias')): part.weight.copy_(t(wn,True)); part.bias.copy_(t(q+b))
            l.n1.weight.copy_(t(q+'attention.output.LayerNorm.weight')); l.n1.bias.copy_(t(q+'attention.output.LayerNorm.bias')); l.n2.weight.copy_(t(q+'output.LayerNorm.weight')); l.n2.bias.copy_(t(q+'output.LayerNorm.bias'))
    return m
def decode(o):
    c=o[:,:3].argmax(-1).tolist(); k=o[:,3:3+K].log_softmax(-1); s=o[:,3+K:].argmax(-1).tolist(); segs=[]; cur=None
    for i,x in enumerate(c):
        if x==1 or(x==2 and cur is None): cur=[i,i]; segs.append(cur)
        elif x==2: cur[1]=i
        else: cur=None
    out=[]
    for a,b in segs: m=k[a:b+1].mean(0); out.append((KINDS[int(m.argmax())],float(m.max().exp()),a,b+1))
    return out,[SLOTS[x] for x in s]
def run(m,sents,bs=128):
    """What the model makes of plain sentences: [(words, parts, slots, kind of the whole, how sure)]"""
    m.eval(); R=[None]*len(sents); idx=sorted(range(len(sents)),key=lambda i:len(sents[i]))
    with torch.no_grad():
        for j in range(0,len(idx),bs):
            q=idx[j:j+bs]; b=[]
            for i in q: ws=[x[0] for x in fold([(w,'I') for w in sents[i].lower().replace(',',' ').split()])][:46] or ['ok']; b.append((ws,(enc(ws,appflags(ws),[int(w in NAMESET) for w in ws],[0]*len(ws)),[1]*len(ws),[0]*len(ws),[0]*len(ws))))
            I,A,E,T,_=collate([x[1] for x in b]); o=m(I,A,E,T)
            for i,(ws,_),y in zip(q,b,o):
                y=y[:len(ws)]; segs,sl=decode(y); g=y[:,3:3+K].log_softmax(-1).mean(0); R[i]=(ws,segs,sl,KINDS[int(g.argmax())],float(g.max().exp()))
    m.train(); return R
OLD={'do':None,'ask':None,'give':{'give','message','mail','reply'},'call':{'call','redial'},'find':{'find','near','inside'},'play':{'play','media_play'},'fetch':{'fetch','screenshot'},'get':{'get','inside'},'open':{'open','settings'},'pause':{'pause','media_pause'},'stop':{'stop','sleep'},'resume':{'resume','media_play'}}
def held():
    rows=[]
    for l in open('../../engine/src/test/resources/held.txt',encoding='utf8'):
        if '=>' in l and l[0]!='#': s,a=l.strip().split(' => '); rows.append((s,[p.split(' ',1)[0] for p in a.split(' ; ')]))
    return rows
def strangers(): return [l.rstrip('\n').split('\t') for l in open("strangers.tsv",encoding='utf8')]
def judge(m,show=0):
    h=held(); r=run(m,[x[0] for x in h]); ok=0
    for (s,want),(ws,segs,sl,k,p) in zip(h,r): ok+=len(segs)==len(want) and all((g[0] not in('none','stop','pause','resume') if OLD.get(w,0) is None else g[0] in OLD.get(w,{w})) for g,w in zip(segs,want))
    t=strangers(); r=run(m,[x[2] for x in t]); good=sum(a[0]==b[3] for a,b in zip(t,r)); one=sum(a[0]==b[3] and len(b[1])==1 for a,b in zip(t,r)); sure=[(b[4]>.8,a[0]==b[3]) for a,b in zip(t,r)]; n=sum(x for x,_ in sure); w=sum(x and not y for x,y in sure)
    miss={}
    for a,b in zip(t,r):
        if a[0]!=b[3]: miss[(a[0],b[3])]=miss.get((a[0],b[3]),0)+1
    return f'held {ok}/{len(h)}  strangers {good/len(t):.3f} (in one part {one/len(t):.3f})  sure {n/len(t):.2f} of which wrong {w/max(n,1):.3f}',sorted(miss.items(),key=lambda x:-x[1])[:show]
if __name__=='__main__':
    E=os.environ.get; out,steps,layers,B=sys.argv[1],int(sys.argv[2]),int(E('LAYERS','6')),int(E('BATCH','64')); torch.set_num_threads(int(E('THREADS','6'))); torch.manual_seed(1)
    m=base(layers)
    if len(sys.argv)>3: m.load_state_dict(torch.load(sys.argv[3],weights_only=False)['m'])
    if os.environ.get('FREEZE'): m.e.weight.requires_grad_(False)
    print('numbers',sum(p.numel() for p in m.parameters()),'of them in the layers',sum(p.numel() for l in m.l for p in l.parameters()),flush=True)
    top=[p for n,p in m.named_parameters() if n.startswith(('out','x.'))]; low_=[p for n,p in m.named_parameters() if p.requires_grad and not n.startswith(('out','x.'))]; LR=float(os.environ.get('LR','2e-4'))
    opt=torch.optim.AdamW([{'params':low_,'b':LR},{'params':top,'b':1.5e-3}],lr=LR,weight_decay=.01); dl=torch.utils.data.DataLoader(DS(steps,B,int(os.environ.get('SEED','1000'))),batch_size=None,num_workers=2,prefetch_factor=6); t=time.time(); al=0
    for i,(I,A,E,T,Y) in enumerate(dl):
        if i>=steps: break
        f=min(1,(i+1)/80)*(.5*(1+math.cos(math.pi*i/steps))*.97+.03)
        for g in opt.param_groups: g['lr']=g['b']*f
        o=m(I,A,E,T); ls=.05; loss=F.cross_entropy(o[...,:3].transpose(1,2),Y[0],ignore_index=-100)+F.cross_entropy(o[...,3:3+K].transpose(1,2),Y[1],ignore_index=-100,label_smoothing=ls)+F.cross_entropy(o[...,3+K:].transpose(1,2),Y[2],ignore_index=-100)
        opt.zero_grad(); loss.backward(); nn.utils.clip_grad_norm_(m.parameters(),1.); opt.step(); al=.97*al+.03*float(loss.detach()) if i else float(loss.detach())
        if i==20: print('per step',round((time.time()-t)/21,2),'s, shape',tuple(I.shape),flush=True)
        if (i+1)%int(os.environ.get('EVERY','250'))==0 or i+1==steps: print(f'{i+1:5d} loss {al:.3f}  {time.time()-t:.0f} s  ',judge(m)[0],flush=True); torch.save({'m':m.state_dict(),'layers':layers,'kinds':KINDS,'slots':SLOTS,'keep':KEEP},out)
    a=judge(m,40); print(a[0]); print(a[1])
