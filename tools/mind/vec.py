# What words mean, as 48 numbers each, taken from all-MiniLM-L6-v2 (Apache 2.0)
import glob,json,re,time,numpy as np, onnxruntime as ort
from tokenizers import Tokenizer
import words as W, gen
from pathlib import Path
# huggingface-cli download sentence-transformers/all-MiniLM-L6-v2 tokenizer.json onnx/model.onnx
d=glob.glob(str(Path.home()/'.cache/huggingface/hub/models--sentence-transformers--all-MiniLM-L6-v2/snapshots/*'))[0]+'/'
tk=Tokenizer.from_file(d+'tokenizer.json'); tk.no_padding(); tk.no_truncation()
v=tk.get_vocab(); base=[w for w,i in sorted(v.items(),key=lambda x:x[1]) if re.fullmatch('[a-z]{2,}',w)]
own=set()
for k in dir(W):
    x=getattr(W,k)
    if isinstance(x,list):
        for s in x: own.update(re.findall("[a-z']{2,}",s.lower()))
for ps in gen.P.values():
    for p in ps: own.update(re.findall("[a-z']{2,}",re.sub(r'\{\w+\}',' ',p).lower()))
hand=[l.split('=>')[0] for l in open('../../engine/src/test/resources/phrases.txt',encoding='utf8') if '=>' in l]
for l in hand: own.update(re.findall("[a-z']{2,}",l.lower()))
more='''wallpaper publish publishing upload uploading compose composer tweet retweet repost caption hashtag mention username notification notifications unread archive mute unmute unfollow subscribe unsubscribe playlist subtitles captions fullscreen landscape portrait screenshot screenshots thumbnail emoji emojis gif sticker stickers doodle doodles filter filters brightness contrast saturation sharpness exposure vignette crop rotate flip mirror collage watermark checkout cart basket wishlist coupon voucher promo refund cancellation invoice receipt recliner balcony economy sleeper berth coach itinerary layover boarding vegetarian vegan spicy topping toppings crust dressing beverage dessert appetizer refill reorder pickup dropoff rideshare carpool autorickshaw scooter helmet login logout signup password passcode username dashboard toggle dropdown checkbox slider scrollbar navigation breadcrumb homepage webpage hyperlink bookmark bookmarks incognito download downloads downloading install uninstall update updates reboot restart bluetooth hotspot wifi tethering flashlight torch vibrate ringtone voicemail speakerphone dialpad contacts gallery slideshow panorama selfie selfies portrait livestream podcast podcasts audiobook remix acoustic instrumental karaoke lyrics'''.split()
own.update(more)
words=list(dict.fromkeys(base[:13000]+sorted(own)))
s=ort.InferenceSession(d+'onnx/model.onnx',providers=['CPUExecutionProvider']); names=[i.name for i in s.get_inputs()]
def embed(ws):
    es=[tk.encode(w) for w in ws]; n=max(len(e.ids) for e in es); I=np.zeros((len(ws),n),np.int64); M=I.copy()
    for i,e in enumerate(es): I[i,:len(e.ids)]=e.ids; M[i,:len(e.ids)]=1
    f={'input_ids':I,'attention_mask':M}; 
    if 'token_type_ids' in names: f['token_type_ids']=np.zeros_like(I)
    h=s.run(None,f)[0]; m=M[...,None]; x=(h*m).sum(1)/m.sum(1); return x/np.linalg.norm(x,axis=1,keepdims=True)
t=time.time(); X=np.concatenate([embed(words[i:i+256]) for i in range(0,len(words),256)]); print(len(words),'words in',round(time.time()-t,1),'s')
mu=X.mean(0); Y=X-mu; U,S,Vt=np.linalg.svd(Y,full_matrices=False); D=48; Z=Y@Vt[:D].T; Z/=np.linalg.norm(Z,axis=1,keepdims=True); print('kept',round(float((S[:D]**2).sum()/(S**2).sum()),2))
q=np.clip(np.round(Z*127/np.abs(Z).max()),-127,127).astype(np.int8); np.savez('vec.npz',words=np.array(words),q=q,mu=mu,V=Vt[:D],scale=np.abs(Z).max()/127)
ix={w:i for i,w in enumerate(words)}
def near(w,n=8):
    z=Z@Z[ix[w]]; return ', '.join(words[i] for i in np.argsort(-z)[1:n+1])
for w in ('post','publish','selfie','order','continue','cheapest','crown','evening','caption'): print(w,'~',near(w))
