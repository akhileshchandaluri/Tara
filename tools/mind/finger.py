# Teaches the second model: what to press on a screen for a request. The screens are made up out of things.txt.
# python finger.py OUT.pt STEPS SENSE.pt [from.pt]      python finger.py show SEED HOW_MANY
# It reads with the table of words of the first model, so that one has to be finished before.
import os,sys,re,math,time,random,json,numpy as np,torch,torch.nn as nn,torch.nn.functional as F
import sense as T, sentences as S, words as W
R=random; c=R.choice; w=W.w
ROLES=['button','field','switch','check','tab','item','slider','image','text','list','other','option','dropdown']; NF=len(ROLES)+7
THINGS={}
for l in open('things.txt',encoding='utf8'):
    if l[0]=='#' or l.count(' | ')<4: continue
    p=l.rstrip('\n').split(' | '); n,where,lab,ask,via=p[0].strip(),p[1].strip(),p[2],' | '.join(p[3:-1]),p[-1]
    THINGS[n]=(where,[x.strip() for x in lab.split(';') if x.strip()],[x.strip().replace('|)?','|)').replace(')?',')') for x in ask.split(';') if x.strip()],[x.strip() for x in via.split(',') if x.strip() not in('-','')])
APPS={'v':1.5,'s':1.7,'c':1.2,'m':1.,'o':1.5,'f':1.1,'r':.8,'t':1.,'g':.8,'p':.7,'n':.5,'b':.9,'y':.6,'k':.9,'h':.6,'a':.5,'x':.4,'w':.3}
TABS={'alarmtab','timertab','watchtab','worldclock','bedtime','contactstab','recentcalls','dialpad','favcontacts','savedplaces','contribute','movies','events','albums','videomode','portrait','home_tab','search','reels','profile','cart','orders','calls','status','network','jobs','library','activity','dms','newpost','trending'}; FIELDS={'search','address_bar','comments','message'}
ADJ=w('best|new|old|funny|easy|quick|amazing|official|full|latest|top 10|how to make|why|the truth about|inside|learn|my first|relaxing|epic|simple|beginner|cheap|expensive|secret|real|5 minute|24 hours in|a day in|review of|making of|story of|unboxing|the last|homemade|crazy|beautiful|tiny|giant|hidden|perfect|spicy|classic|modern')
NOUN=w('chicken biryani|guitar lesson|python tutorial|iphone 17|street food|goa trip|morning yoga|cricket match|wedding dance|home workout|budget laptop|paneer tikka|train journey|wildlife|space station|chess opening|cake recipe|college vlog|bike ride|car review|ghost story|stock market|exam tips|cat compilation|dog training|makeup look|hair style|room tour|gaming setup|drone shots|old temple|village life|pottery|painting|magic trick|science experiment|history of india|ramayana|rain sounds|piano music|lofi beats|movie trailer|interview questions|resume tips|english speaking|solar panel|electric scooter|water bottle|running shoes|black t shirt|cotton kurta|wireless earbuds|phone cover|steel lunch box|study lamp|office chair|yoga mat|leather wallet|smart watch|face wash|mango pickle|masala dosa|veg burger|cold coffee|chocolate cake|butter naan|fried rice|margherita pizza|momos|ice cream|fruit salad|filter coffee|idli sambar')
TAIL=w('||||for beginners|in hindi|in telugu|with friends|under 500|at home|in 10 minutes|explained|part 2|2026|full video|with english subtitles|step by step|gone wrong|live|| - {who}|by {who}')
def title(): return re.sub(r'\s+',' ',f'{c(ADJ) if R.random()<.75 else ""} {c(NOUN)} {c(TAIL)}'.replace('{who}',c(W.NAMES).title())).strip()
LONG=['Go to detail page for "{t}"','Rated {r} out of 5 stars by {n} reviews. Go to review section.','{t}, {n} views, {w}','Apply the filter {f} to narrow results','{t}, Photo by {w}','{t}. Button','Open {t}','{w}, Local Guide · {n} photos','{t} in stock, free delivery tomorrow','Image of {t}']
def long(): return c(LONG).replace('{t}',title()).replace('{r}',f'{R.randint(2,4)}.{R.randint(0,9)}').replace('{n}',str(R.randint(2,2000))).replace('{w}',c(W.NAMES).title()).replace('{f}',c(['4 Stars and Up','Most Purchased','Value Picks','Under 500','New Arrivals']))
def cap(s): return s[:1].upper()+s[1:] if R.random()<.8 else (s.title() if R.random()<.5 else s)
MONEY=lambda: c(['₹','Rs. ','₹ '])+str(R.randint(1,99)*c([10,50,100]))
def fill(p,e):
    def f(m):
        k=m.group(1)
        if k not in e: e[k]={'who':lambda:c(W.NAMES).title(),'n':lambda:c([str(R.randint(2,999)),f'{R.randint(1,99)}.{R.randint(1,9)}K','1,204','2']),'thing':lambda:title() if R.random()<.4 else c(NOUN),'place':lambda:c(['Hyderabad','Kondapur','Home','Office','Bengaluru','Madhapur','Chennai','Gachibowli','Pune']),'lang':lambda:c(['Hindi','Telugu','English','Tamil']),'talk':lambda:c(W.TALK)}[k]()
        return e[k]
    return re.sub(r'\{(\w+)\}',f,p)
def ask(p,e):
    out=[]; S.walk(S.parse(fill(p,e).lower().replace("'s story","s story")),out); out=S.vary([(x,'O') for x,_ in out]); return [x for x,_ in out]
def item(a):
    """Something the app is about: (label, how it may be called, its other names)"""
    t=title(); who=c(W.NAMES).title(); r=R.random()
    if a in 'v': l=c([f'{cap(t)}, {R.randint(1,59)} minutes, {R.randint(10,59)} seconds',f'{cap(t)} – {R.randint(2,40)} minutes – {who} – {R.randint(2,900)}K views – 2 days ago – play video',cap(t),f'{cap(t)} - {who} - {R.randint(1,9)}M views']); return l,t,who
    if a in 's': l=c([f'{who} {c(["posted a photo","shared a post","· 2nd","liked this","commented"])}',f'{cap(t)}',f'Photo by {who}, {R.randint(2,30)} minutes ago']); return l,(t if l.lower().startswith(t[:6]) else ''),who
    if a in 'cg': m=S.text(); l=c([f'{who}, {m}, {R.randint(1,12)}:{R.randint(10,59)} {c(["AM","PM"])}',f'{who}',f'{who}, {m}',f'{c(["Mom","Dad","College friends","Family group","Office team","Swiggy","HDFC Bank","Amazon"])}, {m}']); return l,'',l.split(',')[0]
    if a in 'm': l=c([f'{cap(t)}, {who}',cap(t),f'{c(["Kesariya","Tum Hi Ho","Believer","Perfect","Naatu Naatu","Shape of You","Channa Mereya","Blinding Lights"])}, {who}']); return l,l.split(',')[0].lower(),who
    if a in 'ofrt': l=c([f'{cap(t)}, {MONEY()}',f'{cap(t)}',f'{cap(t)}, {R.randint(3,4)}.{R.randint(0,9)} stars, {MONEY()}',f'{cap(c(NOUN))} {MONEY()}']); return l,re.split(r'[,₹]|Rs',l)[0].strip().lower(),''
    if a in 'p': l=c([f'Photo taken on {R.randint(1,30)} Dec 2026 {R.randint(1,12)}:{R.randint(10,59)}',f'{c(["Camera","Goa","WhatsApp Images","Screenshots","Birthday","College"])}, {R.randint(2,400)} items']); return l,l.split(',')[0].lower(),''
    l=c([f'{cap(t)}',f'{who}',c(['Accounts and backup','Notifications','Lock screen','Security and privacy','Location','Google','General management','Advanced features','Accessibility','Digital Wellbeing'])]); return l,l.lower(),''
FILLER=w('sponsored|2 days ago|see translation|results|recommended for you|top picks|today|yesterday|new|popular near you|based on your history|free delivery|limited time deal|inspired by your shopping trends|all|music|mixes|gaming|news|people you may know|suggested for you|1,204 likes|liked by others|deliver in 30 mins|arrives tomorrow|9:41|online|last seen recently|typing…|page 2 of 5|terms apply|about 4,20,000 results|this is a business account|you may also like|frequently bought together|in stock')
ITEMASK=['(open|play|show me|click on|tap|select|go to|watch|choose|see) [the|that] [one|video|post|item|chat|product|song]? [about|called|named|with|on|for|of|that says]? {k}','(open|play|select) {k} [please|for me|now]','{k} (kholo|chalao|open karo|dikhao|open cheyyi|pettu|chupinchu)','the (one|video|post|song|product) (about|called|with|on|by) {k}','{k}']
WHOASK=['(open|show me|go to|see|read) [the]? (chat|conversation|messages|post|video|song|one|story|mail) [with|from|by|of]? {k}','(open|go to|show me) {k} [chat|profile|page]?','{k} (ka|ki|ke) (chat|message|post|video) (kholo|dikhao|open karo)','(message|chat with|text) {k}','(play|open) the one by {k}']
def words(k,full=False):
    """How somebody would name a thing they see: a few of its telling words."""
    x=[y for y in re.sub(r'[^a-z0-9₹ ]',' ',k.lower()).split() if y]
    if not x: return []
    n=len(x) if full or R.random()<.35 else R.randint(1,min(4,len(x))); i=R.randint(0,len(x)-n); y=x[i:i+n]
    return y if any(len(z)>2 and z not in('the','for','with','and') for z in y) else x
SPARE=[k for k in S.ONE if k not in('inside','tap','scroll','back','close','give','reply','type','open','find','play','screenshot','wide','narrow','next','previous','media_play','media_pause','settings','edit','post','call','message','get','answer','hangup','photo','selfie','camera','zoom','keep','update_apps','install','inbox','notes','stop','pause','resume','change','undo','again','home','shade','quick','video','fetch','login','mute','unmute')]
def node(label,role,x,y,click=True,on=False,sel=False): return {'l':label,'r':role,'x':x,'y':y,'c':click,'on':on,'s':sel}
def screen():
    """(goal words, nodes, right ones, on the way, nothing)"""
    a=R.choices(list(APPS),list(APPS.values()))[0]; here=[n for n,t in THINGS.items() if a in t[0]]; any_=[n for n,t in THINGS.items() if t[0]=='*']
    k=min(len(here),R.choices([R.randint(2,6),R.randint(5,12),R.randint(10,20)],[25,50,25])[0]); on=R.sample(here,k)+R.sample(any_,R.choices([0,1,2,3],[30,40,20,10])[0]); N=[]; env={n:{} for n in on}; at={}
    who=c(W.NAMES).title()
    for n in on:
        if 'who' in ''.join(THINGS[n][1]) and R.random()<.6: env[n]['who']=who
        role='tab' if n in TABS and R.random()<.6 else 'field' if n in FIELDS and R.random()<.45 else c(['button','button','button','image','item','other','option'])
        x,y=R.random(),R.random()
        if role=='tab': y=c([.95,.95,.96,.12]); x=R.random()
        if n in('back','menu') : x,y=.06,.05
        if n in('more','search','cart','cast','settings') and role!='tab' and R.random()<.6: x,y=R.uniform(.75,.97),.05
        at[n]=len(N); lab=fill(c(THINGS[n][1]),env[n])
        if n not in('like','ok','no') and R.random()<.12: lab+=c([' button',', button',', tab','. Double tap to open'])
        N.append(node(lab,role,x,y,sel=role=='tab' and R.random()<.2))
    items=[]
    for _ in range(R.choices([0,R.randint(1,4),R.randint(4,10)],[22,33,45])[0]):
        l,t,h=item(a); items.append((len(N),t,h)); N.append(node(l,c(['item','item','item','image','button','text']),R.uniform(.2,.8),R.uniform(.12,.9)))
        if R.random()<.12 and 'more' not in on: N.append(node('More options','button',.95,N[-1]['y']+.01))
    if a in 'bowtfvs' and R.random()<(.75 if a=='b' else .22):
        N+=[node('Open the home page','button',.06,.057),node('Connection is secure','item',.156,.057),node(c(['m.youtube.com/results','amazon.in/s?k=shoes','en.wikipedia.org/wiki/India','swiggy.com/restaurants','github.com','bookmyshow.com/explore','google.com/search?q=news']),'field',.4,.057),node('New tab','button',.7,.057),node('Switch or close tabs','button',.825,.057),node(c(['More options','Update available. More options','Customise and control Google Chrome']),'button',.94,.057)]
        for n,q in(('newtab',3),('tabs',4),('more',5)):
            if n not in at: at[n]=len(N)-6+q; on.append(n); env[n]={}
    if a in 'bw' or R.random()<.12:
        for x in re.split(r' (?=\S+ \S+)',S.text()+' '+title())[:R.randint(2,14)]: N.append(node(x,c(['text','text','item']),R.random(),R.uniform(.3,.95),click=R.random()<.3))
    for _ in range(R.randint(0,7)): N.append(node(cap(c(FILLER)) if R.random()<.7 else S.text(),'text',R.random(),R.random(),click=R.random()<.12))
    for _ in range(R.choice([0,0,0,1,2,4])): N.append(node(long(),c(['item','button','text','image']),R.random(),R.uniform(.2,.95),click=R.random()<.8))
    if a=='y' or R.random()<.05:
        for s in R.sample(['Wi-Fi','Bluetooth','Dark mode','Location','Auto rotate','Mobile data','Airplane mode','Notifications','Autoplay','Show previews'],R.randint(1,4)): N.append(node(s,'switch',.9,R.random(),on=R.random()<.5))
    r=R.random(); right=set(); way=set(); goal=None
    def same(n): return {i for i,x in enumerate(N) if at.get(n)==i}
    if r<.52:
        pool=[n for n in on]; n=c(pool); goal=ask(c(THINGS[n][2]),env[n]); right=same(n)
        # "Close" and "Not now" are the same wish, and so are two names for one thing.
        alt={'ok':['nextstep'],'nextstep':['ok'],'close':['no','back'] if R.random()<.5 else ['no'],'dms':['message'] if False else [],'my_story':['stories'] if False else []}.get(n,[])
        for m in alt:
            if m in at and n in('close','ok','nextstep'): right|=same(m)
    elif r<.70:
        far=[(n,v) for n in here if n not in on for v in [THINGS[n][3]] if any(z in at for z in v)]
        if far:
            n,v=c(far); goal=ask(c(THINGS[n][2]),{})
            # The nearest way leads there: the first in the list that is in sight.
            z=next(z for z in v if z in at); way=same(z)
            # What hides behind a general menu is a guess, and a guess must not look like knowledge.
            if z in('more','menu') and a!='b' and R.random()<.45: way=set()
    elif r<.85 and items:
        i,t,h=c(items); k=words(t) if t and (not h or R.random()<.7) else words(h,True) if h else []
        if k:
            goal=[x for x,_ in (lambda o:(S.walk(S.parse(c(ITEMASK if k!=words(h,True) or not h else [q for q in WHOASK if a in 'cs' or 'message|' not in q]).replace('?','').replace('{k}',' '.join(k))),o),o)[1])([])]
            hits=[j for j,x in enumerate(N) if x['c'] and all(q in re.sub(r'[^a-z0-9₹ ]',' ',x['l'].lower()).split() for q in k)]
            right=set(hits) if 0<len(hits)<=2 else {i}
            if len(hits)>2: goal=None; right=set()
    if goal is None:
        # Asked for what isn't here, or for something that has nothing to do with the screen.
        q=R.random()
        if q<.55:
            far=[n for n in THINGS if n not in on and THINGS[n][0]!='*' and not any(z in at for z in THINGS[n][3])]; n=c(far); goal=ask(c(THINGS[n][2]),{})
            near={'saved':['save'],'save':['saved'],'dms':['message','newchat'],'message':['dms'],'my_story':['stories'],'stories':['my_story'],'settings':['gear'],'gear':['settings'],'more':['menu'],'menu':['more'],'follow':['followers','unfollow'],'unfollow':['follow'],'voicecall':['calls','calldriver','videocall'],'send':['share','forward'],'share':['send','forward'],'forward':['share','send'],'delete':['remove'],'remove':['delete'],'ok':['nextstep'],'comments':['chatcall'],'search':['address_bar'],'address_bar':['search'],'subscribe':['unsubscribe'],'unsubscribe':['subscribe'],'profile':['editprofile','contact'],'channel':['profile','contact'],'contact':['profile','channel'],'speed':[],'gallery':['attach'],'camera':['gallery'],'wifi':['settings'],'downloads':['download'],'download':['downloads'],'watchlater':['save','library'],'playlistadd':['save','library'],'mute':['micoff'],'play':['live'],'cancelride':['no','close'],'address':['city'],'city':['address'],'checkout':['buynow'],'buynow':['checkout','addcart'],'addcart':['buynow','plus'],'plus':['addcart'],'dark':['display'],'update':[],'addalarm':['alarmtab','plusfab'],'newnote':['plusfab','newevent'],'newevent':['plusfab','newnote'],'plusfab':['newnote','newevent','newfolder','addalarm','newpost'],'shutter':['videomode'],'startbtn':['play','startnav'],'stopbtn':['pause'],'hold':['mute','micoff'],'callbtn':['voicecall'],'homepage':['home_tab'],'home_tab':['homepage'],'installhere':[],'getapp':['install','addhome'],'install':['getapp'],'translatepage':['readlang','language'],'readlang':['language'],'language':['readlang'],'allmail':['dms'],'recentcalls':['calls'],'calls':['recentcalls'],'contactstab':['people'],'brand':['filter'],'today':['datepick'],'schedule':['datepick'],'nearplaces':['search'],'savedplaces':['saved'],'saved':['savedplaces'],'selectpics':['selectall'],'selectall':['selectpics']}.get(n,[])
            if any(z in at for z in near): goal=None
        if goal is None:
            goal=[x for x,_ in S.vary(S.part(c(SPARE)))] if q<.9 else ' '.join(W.w(c(S.CHAT))).split()
    if not right and not way and R.random()<.0: pass
    if R.random()<.16: goal=c(S.LEAD).split()+goal
    if R.random()<.08: goal=goal+c(S.TAIL).split()
    goal=[S.slip(x) for x in goal][:26]
    o=sorted(range(len(N)),key=lambda i:(round(N[i]['y'],2),N[i]['x'])); back={j:i for i,j in enumerate(o)}; N=[N[i] for i in o]
    return goal,N,{back[i] for i in right},{back[i] for i in way}
MOST=360; EACH=9
def lab(s): return re.sub(r'\s+',' ',re.sub(r'[^a-z0-9₹+/%.&\' ]',' ',s.lower())).strip().split()
def enc(goal,N):
    """ids, features, where each node begins"""
    ids=[T.CLS]; f=[[0]*NF]
    for x in goal:
        for p in T.pieces(x): ids.append(p); f.append([0]*NF)
    ids.append(T.SEP); f.append([0]*NF); at=[]
    for n in N:
        p=[q for x in lab(n['l'])[:12] for q in T.pieces(x)][:EACH] or [T.UNK]
        if len(ids)+len(p)>=MOST: at.append(-1); continue
        at.append(len(ids)); v=[0.]*NF; v[ROLES.index(n['r'])]=1.; k=len(ROLES); v[k]=1.; v[k+2]=n['x']; v[k+3]=n['y']; v[k+4]=float(n['c']); v[k+5]=float(n['on']); v[k+6]=float(n['s'])
        for i,q in enumerate(p): z=list(v); z[k+1]=float(i==0); ids.append(q); f.append(z)
    ids.append(T.SEP); f.append([0]*NF); return ids,f,at
def make(n,seed):
    R.seed(seed); out=[]
    while len(out)<n:
        g,N,r,v=screen(); g=[x[0] for x in T.fold([(q,'I') for q in g])]
        if not g: continue
        ids,f,at=enc(g,N)
        if any(at[i]<0 for i in r|v): continue
        out.append((ids,f,at,r,v))
    return out
def collate(b):
    n=max(len(x[0]) for x in b); m=max(len(x[2]) for x in b); B=len(b); I=np.zeros((B,n),np.int64); A=np.zeros((B,n),np.float32); E=np.zeros((B,n,NF),np.float32); P=np.zeros((B,m),np.int64); M=np.zeros((B,1+2*m),bool); Y=np.zeros((B,1+2*m),np.float32)
    for i,(ids,f,at,r,v) in enumerate(b):
        I[i,:len(ids)]=ids; A[i,:len(ids)]=1; E[i,:len(ids)]=f; M[i,0]=True
        for j,p in enumerate(at):
            if p>=0: P[i,j]=p; M[i,1+j]=M[i,1+m+j]=True
        for j in r: Y[i,1+j]=1
        for j in v: Y[i,1+m+j]=1
        if not r and not v: Y[i,0]=1
    return [torch.from_numpy(x) for x in(I,A,E,P,M,Y)]
class DS(torch.utils.data.IterableDataset):
    def __init__(s,steps,b,seed): s.steps,s.b,s.seed=steps,b,seed
    def __iter__(s):
        k=torch.utils.data.get_worker_info(); q=[]
        for i in range(s.steps//k.num_workers+1):
            if not q: x=make(s.b*10,s.seed+k.id*1000003+i); x.sort(key=lambda z:len(z[0])); q=[x[j:j+s.b] for j in range(0,len(x),s.b)]; R.shuffle(q)
            yield collate(q.pop())
class Finger(nn.Module):
    def __init__(s,layers=4,far=512):
        super().__init__(); s.e=nn.Embedding(30522,384); s.p=nn.Embedding(far,384); s.n=nn.LayerNorm(384,eps=1e-12); s.x=nn.Linear(NF,384); s.l=nn.ModuleList(T.Layer() for _ in range(layers)); s.two=nn.Linear(384,2); s.no=nn.Linear(384,1); nn.init.zeros_(s.x.weight); nn.init.zeros_(s.x.bias)
    def forward(s,I,A,E,P,M):
        d=.1 if s.training else 0.; x=s.e(I); x=F.dropout(s.n(x+s.p(torch.arange(I.shape[1]))[None]+s.t),d)+s.x(E); m=(A>0)[:,None,None,:]
        for l in s.l: x=l(x,m,d)
        t=s.two(torch.gather(x,1,P[...,None].expand(-1,-1,384))); return torch.cat([s.no(x[:,0]),t[...,0],t[...,1]],1).masked_fill(~M,-1e4)
def base(layers,A=None):
    z=T.weights(); m=Finger(layers); q=T.base(6); sd=q.state_dict(); a=torch.load(A,weights_only=False)['m'] if A else sd
    with torch.no_grad():
        m.e.weight.copy_(a['e.weight']); m.p.weight.copy_(torch.from_numpy(z['embeddings.position_embeddings.weight'].copy())); m.n.weight.copy_(sd['n.weight']); m.n.bias.copy_(sd['n.bias']); m.register_buffer('t',sd['t'].clone())
        for i in range(layers): m.l[i].load_state_dict({k[len(f'l.{i}.'):]:v for k,v in sd.items() if k.startswith(f'l.{i}.')})
    m.e.weight.requires_grad_(False); return m
def judge(m,b):
    m.eval(); ok=n=sure=bad=none=nn_=press=wrong=0; m2=0
    with torch.no_grad():
        for I,A,E,P,M,Y in b:
            p=m(I,A,E,P,M).softmax(-1); top=p.argmax(-1); hit=Y.gather(1,top[:,None])[:,0]>0; ok+=int(hit.sum()); n+=len(I); s=p.max(-1).values
            go=(top>0)&(s>.8); press+=int(go.sum()); wrong+=int((go&~hit).sum())
    m.train(); return f'right {ok/n:.3f}  presses {press/n:.2f} of which wrong {wrong/max(press,1):.3f}'
if __name__=='__main__':
    if sys.argv[1]=='show':
        R.seed(int(sys.argv[2])); 
        for _ in range(int(sys.argv[3])): g,N,r,v=screen(); print(' '.join(g),'=>',[N[i]['l'] for i in r] or ('via',[N[i]['l'] for i in v]) if (r or v) else 'nothing','   among',[x['l'][:28] for x in N][:14])
        s=time.time(); make(500,1); print('per second',round(500/(time.time()-s))); sys.exit()
    E=os.environ.get; out,steps,Apt,layers,B=sys.argv[1],int(sys.argv[2]),sys.argv[3],int(E('LAYERS','4')),int(E('BATCH','24')); torch.set_num_threads(int(E('THREADS','7'))); torch.manual_seed(1); m=base(layers,Apt)
    if len(sys.argv)>4: m.load_state_dict(torch.load(sys.argv[4],weights_only=False)['m'])
    print('numbers',sum(p.numel() for p in m.parameters() if p.requires_grad),flush=True); dev=[collate(make(48,990000+i)) for i in range(16)]
    top=[p for n,p in m.named_parameters() if n.startswith(('two','no','x.'))]; rest=[p for n,p in m.named_parameters() if p.requires_grad and not n.startswith(('two','no','x.'))]; LR=float(os.environ.get('LR','2e-4'))
    opt=torch.optim.AdamW([{'params':rest,'b':LR},{'params':top,'b':1e-3}],lr=LR,weight_decay=.01); dl=torch.utils.data.DataLoader(DS(steps,B,int(os.environ.get('SEED','5000'))),batch_size=None,num_workers=2,prefetch_factor=6); t=time.time(); al=0
    for i,(I,A,E,P,M,Y) in enumerate(dl):
        if i>=steps: break
        f=min(1,(i+1)/80)*(.5*(1+math.cos(math.pi*i/steps))*.97+.03)
        for g in opt.param_groups: g['lr']=g['b']*f
        lp=m(I,A,E,P,M).log_softmax(-1); loss=-(torch.logsumexp(lp.masked_fill(Y==0,-1e9),-1)).mean(); opt.zero_grad(); loss.backward(); nn.utils.clip_grad_norm_([p for p in m.parameters() if p.requires_grad],1.); opt.step(); al=.97*al+.03*float(loss.detach()) if i else float(loss.detach())
        if i==20: print('per step',round((time.time()-t)/21,2),'s, shape',tuple(I.shape),flush=True)
        if (i+1)%int(os.environ.get('EVERY','300'))==0 or i+1==steps: print(f'{i+1:5d} loss {al:.3f}  {time.time()-t:.0f} s  ',judge(m,dev),flush=True); torch.save({'m':m.state_dict(),'layers':layers},out)
