# Makes up sentences together with what they mean. (a|b) picks one, [x] is there half of the time, {slot} is filled in.
import random,re
import words as W
P={}
def add(kind,text): P.setdefault(kind,[]).extend(l.strip() for l in text.strip().split('\n') if l.strip())
add('selfie','''
(take|click|snap|capture|get|grab|shoot) [me] [a|one|a quick|another|a nice|a good|my] selfie [of (me|mine|myself|us)|with (my friends|{who}|everyone)|here|now|please|quickly]
(take|click|snap|capture|shoot|get) [a|one|a nice|a quick|a good|another] (photo|picture|pic|snap|shot) of (me|myself|us|both of us|all of us|me and {who})
(take|click|snap|capture|shoot|get) (my|our) [own] (photo|picture|pic|snap) [now|please|quickly|nicely|with the timer]
[a|one|quick] selfie [please|now|time|quickly|yaar|bro]
(open|use|switch to|turn on) the (front|selfie) camera [and (click|shoot|take [a|one] (photo|pic|shot|snap))]
(click|snap|capture|shoot|photograph) me [now|please]
[ek|meri|mera] [achi si|badhiya] selfie (lo|le lo|le|lelo|khicho|kheecho|khich lo|nikalo|click karo|lena|khich do)
(meri|hamari|mera) [ek] [achi si|badhiya] (photo|pic|picture|tasveer|foto) (lo|le lo|le|khicho|kheecho|khich lo|khich do|nikalo|click karo)
(naa|na) [oka] (photo|selfie|pic) (teeyi|teesuko|teesko|tiyyi|teyyi)
[oka] selfie (teeyi|teesko|teesuko|teyyi)
i (want|need|would like) (a|one|my) (selfie|picture of me|photo of myself|pic of me)
let's (take|click|do) a selfie [together|now]
(take|click) a (group|mirror|front camera) (selfie|photo|picture)
(photo|picture|pic) of me [please|now]
(open|start) [the] camera [and] (take|click) [a|my] (selfie|photo of me|picture of myself)
get my face in a (photo|picture|shot)
get a (picture|photo|shot) of me with the front camera
can i (get|have) a (selfie|picture of me)
smile and (take|click) (my photo|a selfie|my picture)
cheese take (my picture|a selfie)
''')
add('photo','''
(take|click|snap|capture|get|grab|shoot) [me] [a|one|a quick|another|a nice|a good|the] (photo|picture|pic|snap|shot|image) [of {scene}|here|now|please|quickly]
(take|click|snap|capture|get) [a|one] [clear|close|good|quick] (photo|picture|pic|shot) of {scene}
(capture|snap|photograph|shoot|click) {scene}
(photo|picture|pic) of {scene} [please]
(open|use|switch to) the (back|rear|main) camera [and (click|shoot|take [a|one] (photo|pic|shot|snap))]
(open|start) [the] camera [and] (take|click) [a|one] (photo|pic|picture|snap)
[ek] (photo|pic|picture|foto) (lo|le lo|le|lelo|khicho|kheecho|khich lo|nikalo|click karo|lena|le lena|khich do)
[ek] {scene} (ki|ka) (photo|pic|picture) (lo|le lo|khicho|kheecho|khich lo|nikalo)
(iska|iski|uski|yahan ki) [ek] (photo|pic|picture) (lo|le lo|khicho|kheecho|khich lo)
[oka] (photo|pic) (teeyi|teesko|teesuko|tiyyi)
(idi|deenni) photo (teeyi|teesko)
i (want|need) a (photo|picture) of {scene}
scan {scene} with the camera
get {scene} on camera
''')
add('video','''
(take|record|shoot|make|film|capture|start) [a|one|a short|a quick|a small|a ten second] (video|clip|reel) [of (me|us|{scene}|this)|here|now|please]
(film|record) (me|this|{scene}|us)
[ek] video (banao|lo|record karo|bana do|nikalo)
start (recording|filming) [now|a video]
[oka] video (teeyi|teesko)
''')
add('fetch','''
(take|get|use|pick|open|grab|find|select|choose|share) [the|my] (last|latest|newest|recent|most recent|previous) (photo|picture|pic|screenshot|image|selfie|video) [i (took|clicked)|from (my|the) gallery|in my gallery|from my phone]
(use|pick|choose|select|get|take|open|grab) (a|one|some|any|a nice|that) (photo|picture|pic|image|screenshot) (from|in) (my|the) (gallery|phone|photos|album|camera roll|downloads)
(use|pick|take|get|open) the (photo|picture|pic|selfie) (i just took|i took today|i took yesterday|i clicked now|from today|from this morning|from last night|we just clicked|you just took)
(use|take|get) (my|the) [last] screenshot
(that|the|this) (screenshot|photo|picture|selfie) i (just took|just clicked|took earlier|took now)
(gallery|phone) (se|mein se) [ek] (photo|pic) (lo|nikalo|le lo|uthao)
[meri|mera] (last|pichli|latest|nayi) (photo|pic|screenshot|selfie) (lo|nikalo|uthao|le lo)
(choose|pick) from [my|the] gallery
the (last|latest) (photo|picture|screenshot) (in my gallery|on my phone)
''')
IT='(it|the (photo|picture|pic|selfie|image)|this|that|this (photo|picture|pic))'
ON=f'(it|me|my (head|face|photo|picture|cheek|forehead|shoulder)|the (photo|picture|pic|selfie|image)|this (photo|picture)|him|her|us|that)'
add('edit',f'''
(add|put|draw|place|stick|paste|make|give) [me] {{draw}} [on {ON}|to {ON}|there|over {ON}|above (me|my head)|around (me|my face|us)|in the corner|at the (top|bottom)|behind me|beside me|next to me|near my face]
(add|put|draw|do) (some|a few|a little|any|a small|a nice) (drawing|drawings|doodle|doodles|art|design|designs|decoration|stickers|emojis|scribbles|sketch) [on {ON}|to {ON}|there]
(draw|doodle|sketch|scribble|paint) (something|anything|some stuff|something cute|something funny|something nice) [on {ON}|over {IT}]
(decorate|edit|beautify|retouch|touch up|fix|improve|enhance|colour|style) {IT} [a bit|a little|nicely|for me]
(write|add|put|type) [the text|the words|the caption|the line] {{text}} (on|in|over|onto|at the bottom of|at the top of|across|under) {IT}
(write|put) {{text}} (on it|there|at the bottom|at the top|in the middle|below|above|in big letters|in red|in the corner)
make {IT} [a bit|a little|slightly|much|more|very] (brighter|darker|warmer|cooler|sharper|softer|bigger|smaller|colourful|colorful|black and white|vintage|old school|dark|bright|sepia|black white|grey|gray|dreamy|square|round|better|prettier|vivid|pop)
(turn|convert|change) {IT} (black and white|into black and white|to black and white|to sepia|into a cartoon|to grayscale|vintage|into a sketch)
(increase|reduce|decrease|raise|lower|bump up|turn up) the (brightness|contrast|saturation|sharpness|exposure|warmth|colours) [of {IT}|a bit|a little]
(apply|add|use|put) [a|some|any] [nice|black and white|vintage|retro|warm|cool|cinematic|good|cute|insta] (filter|effect|vignette|blur|glow|tint) [on {ON}|to {ON}]
(blur|remove|change|darken) the background [of {IT}|a bit|a little|please]
(crop|rotate|flip|mirror|trim|resize|straighten|turn|tilt) {IT} [to a square|to the left|to the right|once|by ninety degrees|a bit|properly|horizontally|upside down]
crop [out] (the bottom|the top|the left side|the right side|that guy|my hand|the edges)
(add|put|give it|give me) [a] [white|black|golden|red|thin|thick|polaroid|nice|colourful] (border|frame) [around {IT}|to {IT}]
make the {{noun}} (bigger|smaller|larger|red|blue|black|golden|pink|a bit bigger|a little smaller|wider|darker|lighter)
(move|shift|push|drag|bring) (it|the {{noun}}|that) [a bit|a little|slightly] (up|down|left|right|higher|lower|to the left|to the right|to the centre|to the side|closer)
(remove|delete|erase|take off|get rid of|take away|undo|drop) (the|that) ({{noun}}|last thing|last one|text|drawing|filter|frame|border|sticker|last change)
(take|put) the {{noun}} (off|away|back)
(replace|swap) the {{noun}} (with|for) {{draw}}
[no] {{draw}} instead of the {{noun}}
(add|put|draw) (another|one more|two more|more) ({{noun}}|hearts|stars|flowers)
i want {{draw}} [on {ON}|there|too]
(let me|i want to) (wear|have) {{draw}}
i (look|am) (too dark|dull|pale) [fix it|brighten it]
(brighten|lighten|darken|sharpen|smoothen|soften) {IT} [up] [a bit|a little]
(smooth|smoothen|clean up|whiten) my (skin|face|teeth)
(uspe|us pe|ispe|is pe|photo pe|usme|isme|mere sar pe|mere face pe|sar pe) [ek|thoda] {{draw}} (laga do|lagao|bana do|banao|daal do|dalo|add karo|draw karo|laga)
(uspe|ispe|photo pe|usme) {{text}} (likho|likh do|likh de|likhna)
(isko|usko|photo ko|ise) [thoda] (black and white|bright|dark|bada|chhota|achha|crop|rotate|blur) (karo|kar do|kar de|banao|bana do)
thoda (bright|dark|colourful|sundar) (karo|kar do|bana do)
(daani meeda|photo meeda|deeni meeda) {{draw}} (veyyi|pettu|geeyi)
[add|put] (the|today's) (date|time|location|place) [on it|in the corner|at the bottom|on the photo]
(add|put) my name [on it|there|in the corner|at the bottom]
''')
add('post',f'''
(post|share|upload|publish|put|drop|throw|stick|chuck|add) {IT} [up] (on|to|onto|in) [my|our] {{social}} [story|status|feed|page|profile|account|wall|timeline|reels|stories|dp] [please|now|for me]
(post|share|upload|publish) [on|to] {{social}} [story|status|now|please]
(post|share|upload|publish|put) {IT} (on|to) [my|our] {{social}} [story|status] (saying|with [the|a] caption|with [the] text|with the words|captioned|and write|and say|and caption it|with the line|with) {{text}}
(post|share|upload|publish) (on|to) {{social}} (saying|with [the|a] caption|with [the] text|captioned) {{text}}
(post|share|upload) {IT} [everywhere|online|for everyone|publicly|now]
(put|post|add|keep|set|share|upload) {IT} (on|to|in|as) my (story|status|profile|dp|profile picture|display picture|wall|feed) [on {{social}}]
(make|set) {IT} (my|as my) (dp|profile picture|profile photo|status|display picture) [on {{social}}]
(story|status) (pe|mein|me) (daal do|lagao|laga do|dalo|daalo|daal|rakh do|chadha do)
{{social}} [story|status] (pe|par|mein|me) (daal do|daalo|dalo|daal|post karo|post kar do|post kar de|upload karo|upload kar do|share karo|share kar do|laga do|lagao|chadha do|dal dena) [{{text}} (likh ke|likh kar)]
(isko|ise|usko|photo ko) {{social}} (pe|par|mein) (daal do|dalo|post karo|share karo|upload karo|laga do)
{{social}} (lo|la) (pettu|pettandi|post cheyyi|post chey|share cheyyi|upload cheyyi|veyyi)
(tweet|post|write|share) {{text}} (on|to) {{social}}
tweet [that|saying|this] {{text}}
(put|post|set|write|share|keep) [a|my|the] [new] (status|story|post|tweet|update) [on {{social}}] (saying|that says|with|which says|that) {{text}}
(write|make|create) a [new] (post|tweet|status|story) (on|in) {{social}} (saying|about|that says) {{text}}
(post|share|upload) {IT} with [the|a] (caption|text|line) {{text}}
(let|show) (everyone|the world|my followers|people) [on {{social}}] [see|know] {IT}
(get|have) {IT} (posted|uploaded|shared|published) (on|to) {{social}} [saying {{text}}]
{{social}} it [with {{text}}]
i want {IT} (on|posted on|uploaded to) [my] {{social}} [story|status]
''')
add('give',f'''
(send|share|forward|give|pass) {IT} (to|with) {{who}} [on {{talk}}|via {{talk}}|through {{talk}}|over {{talk}}|in {{talk}}|now|please]
(send|forward) {{who}} {IT} [on {{talk}}|via {{talk}}]
(whatsapp|text|dm|mail|email|message|telegram|snap|ping) {IT} to {{who}} [now|please]
(send|share|forward) {IT} (to|with) {{who}} (saying|with the message|with the text|and say|and tell (him|her|them)|with [a] caption|and write) {{text}}
(send|share|forward) (on|via|through|to) {{talk}} to {{who}}
(send|share) to {{who}} [on {{talk}}]
{{who}} ko [{{talk}} (pe|par)] (bhejo|bhej do|bhej de|bhej|bhejna|send karo|send kar do|forward karo|share karo|de do)
{{who}} ko {{talk}} (karo|kar do|kar de|pe bhej do|pe bhejo|pe send karo)
{{talk}} (pe|par) {{who}} ko (bhejo|bhej do|bhej de|send karo|send kar do)
{{who}} ki [{{talk}} lo] (pampu|pampinchu|send chey|send cheyyi|pampandi)
(tell|inform|let) {{who}} [know] [that] {{text}}
(text|message|msg|whatsapp|ping|dm) {{who}} [on {{talk}}] [that|saying] {{text}}
(send|write|drop) [a|the] (message|text|msg|whatsapp|whatsapp message|note|dm|mail|email) to {{who}} [on {{talk}}] (saying|that|that says|asking|telling (him|her|them)|and say) {{text}}
(say|send) {{text}} to {{who}} [on {{talk}}]
(send|message|text) {{who}} {{text}} [on {{talk}}]
{{who}} ko (bolo|bol do|batao|bata do|message karo|likho) [ki] {{text}}
{{who}} ki {{text}} [ani] (cheppu|message pettu|message chey)
(wish|greet|thank|invite|ask|remind|congratulate) {{who}} [on {{talk}}] [{{text}}]
(reply|respond|answer|write back) [to] {{who}} [saying|that|with] {{text}}
(message|text|whatsapp|dm|write to|contact) {{who}} [on {{talk}}]
(send|show) {{who}} [this|the|my] (photo|picture|pic|selfie|screenshot|video) [on {{talk}}]
and [also] to {{who}}
also (send it|forward it|share it) to {{who}}
''')
add('keep',f'''
(save|keep|store) {IT} [to (my|the) gallery|in (my|the) gallery|on my phone|to photos|only|for me|for later]
(just|only) (save|keep) {IT} [in the gallery|for now|for me]
(don't|dont|do not) (post|share|upload|send) {IT} [anywhere|to anyone|yet]
(gallery mein|phone mein) (save karo|save kar do|rakh do|daal do)
(isko|ise|photo) save (karo|kar do|kar lo)
save (cheyyi|chesuko|chey)
(download|export) {IT} [to my gallery]
(save|keep) a copy [in the gallery]
''')
add('open','''
(open|launch|start|run|bring up|pull up|fire up|show|show me|go to|take me to|get|load|switch to|jump to|head to|get into|go into|go inside) [the|my|up] {app} [app|application] [please|now|for me|quickly]
{app} (kholo|khol do|khol|open karo|open kar do|open kar|chalu karo|chalao|start karo|kholna|dikhao)
{app} (open cheyyi|open chey|teruvu|open cheyi|start cheyyi)
{app} [app|please|open]
[i want|i need|i wanna|let's] [to] (use|open|see|check|go to|go on) {app}
open up {app}
(get me|put me) (to|on|into) {app}
''')
add('find','''
(search|look|check|browse|hunt) [for] {thing} [on|in] {app}
(search|look|search up|look up|find|find me|google|search google for|get me results for) [for] {thing} [on {app}|in {app}|from {app}|{when}]
(search|find|look for|look up) {thing}
{app} (pe|par|mein|me) {thing} (search karo|dhundo|dhoondo|khojo|dekho|search kar do|dikhao)
{thing} (search karo|dhundo|dhoondo|dhund do|khojo)
{app} lo {thing} (vethuku|search cheyyi|search chey|chudu)
(show|show me|get me) {thing} (on|from|in) {app}
[i am|i'm] looking for {thing} [on {app}]
(type|enter|put) {thing} in the search [bar|box] [of {app}]
search {app} for {thing}
''')
add('play','''
(play|put on|start|start playing|stream|listen to|i want to listen to|i want to watch|let's watch|watch|turn on|run|show me) {tune} [on {tunes}|in {tunes}|from {tunes}|for me|now|please]
(play|put on|put) (some|a) (music|song|songs|video|nice song|good music|movie|podcast) [on {tunes}|please]
{tunes} (pe|par|mein) {tune} (chalao|chala do|chala|lagao|laga do|laga|bajao|baja do|play karo|play kar do|dikhao|sunao)
{tune} (chalao|chala do|lagao|laga do|bajao|baja do|play karo|sunao|suna do|laga)
{tunes} lo {tune} (pettu|play cheyyi|play chey|veyyi|pettandi)
{tune} (pettu|play cheyyi|veyyi)
(can you|could you) (play|put on) {tune}
i (feel like|am in the mood for) [listening to|watching] {tune}
''')
add('get','''
(order|buy|get|get me|book|book me|purchase|i want|i need|i want to order|i want to buy|arrange|reserve|grab|fetch me|bring me|find me) {goods} [from {shop}|on {shop}|in {shop}|using {shop}|through {shop}|{when}|at {place}|to {place}|{like}]
(order|buy|get|book|book me) {goods} (from|on|using|through) {shop} [{when}|{like}|to {place}|for {when}]
(book|get|reserve) {goods} (at|for|in|to) {place} {when} [on {shop}|from {shop}] [{like}]
{shop} (se|pe|par) {goods} (mangao|manga do|mangwa do|order karo|order kar do|order kar|book karo|book kar do|lao|le lo|kharido)
{goods} (mangao|manga do|mangwa do|order karo|order kar do|book karo|book kar do|chahiye|bulao)
{shop} (lo|nunchi) {goods} (order cheyyi|order chey|book cheyyi|book chey|teppinchu|konu)
(add|put) {goods} (to|in|into) (my|the) (cart|basket) [on {shop}]
(use|open) {shop} (to|and) (order|book|buy|get) {goods}
i am hungry [order|get me] {goods} [from {shop}]
''')
add('call','''
(call|ring|phone|dial|ring up|call up|give a call to|make a call to|video call|get) {who} [now|please|on speaker|on the phone|on {talk}|quickly|back]
{who} ko (call karo|call kar do|phone karo|phone lagao|call lagao|phone kar|call kar|phone milao|call milao)
{who} ki (call cheyyi|call chey|phone cheyyi|phone chey)
i (want|need) to (talk|speak) to {who}
(connect|put) me (to|through to|with) {who}
(start|make) a (video|voice|whatsapp|group) call (with|to) {who}
(give|have) {who} (a call|a ring|a buzz)
''')
add('pause',f'''
(stop|pause|hold|halt|freeze|leave) [this|that|it|what you are doing|here|there|for now|for a moment|for a second]
(wait|hold on|hang on|one second|one minute|just a second|just a minute|give me a second|not now|hold it|stop stop|wait wait|hold up|ek minute|ek second|ruko|ruk jao|ruk|thoda ruko|thehro|agu|aagu|okka nimisham|aagandi) [please|bro|yaar|tara]
(leave|drop|pause|park|keep) (this|that|it|the (post|photo|booking|order|work)) [aside|there|for now|for a while|for later|on hold]
(first|before that|before this|but first|wait first|no first|pehle|usse pehle|mundu)
(stop|pause|leave) (posting|sending|booking|ordering|this|that|what you're doing|whatever you are doing) [for now|for a while]
(stop|pause) (this|that) and (first|instead)
(isko|ise|abhi) (chhodo|chhod do|rok do|roko|rehne do) [pehle|abhi]
(hold|keep) that thought
''')
add('resume',f'''
(go on|continue|resume|carry on|proceed|keep going|go ahead|start again|unpause|get back to it|back to work|finish it|finish that|complete it|okay go on|continue now) [please|now|then|with it|with that|with the (post|photo|booking|order|picture|selfie|ticket|last one|previous one)|with what you were doing|from where you (left|stopped)|where you left off]
(go|get|come) back to (it|that|the (post|photo|booking|order|picture|selfie|previous task|earlier work)|what you were doing)
(finish|complete|do) (the (post|photo|booking|order|rest|previous one|earlier one)|what you were doing|what you started|the remaining) [now|please]
(ab|phir se|wapas|aage) (karo|chalu karo|continue karo|shuru karo|badho|wahi karo)
(ab) (post|booking|order|photo) (wala|pura) (karo|kar do|complete karo)
(continue cheyyi|malli start cheyyi|continue chey|munduku vellu)
(okay|ok|now) (do the post|finish the booking|go on with the photo|continue the order)
(pick up|start) (where|from where) you (left off|stopped)
''')
add('stop',f'''
(cancel|abort|quit|end|kill|drop|scrap|forget) [it|this|that|everything|the whole thing|the (post|order|booking|job|task)|about it] [please|now|completely]
(never mind|nevermind|leave it|let it be|forget it|forget about it|no need|not needed|don't bother|stop it|stop everything|stop now|just stop|stop|enough|that's enough|that will do|it's okay leave it|don't do it|dont do it|no don't)
(rehne do|chhodo|chhod do|jaane do|mat karo|band karo|bas|bas karo|cancel karo|cancel kar do|kuch nahi|nahi chahiye|oddu|vaddu|vadileyi|apeyi)
i (changed my mind|don't want it anymore|don't need this|don't want that)
''')
add('change',f'''
(make it|make that|change it to|change that to|i want|actually|no|sorry|i mean|i meant|not that) {{n}} [tickets|pieces|people|plates|of them|instead]
(actually|no|sorry|wait|i mean|i meant|no no|rather) [make it|i want|take|choose|pick|go with] {{alter}} [instead|please|not that|only]
(use|take|choose|pick|select|try|go with|prefer) {{alter}} [instead|please|this time]
(make|change) (it|that|the (time|size|date|colour|language|quantity|show|seat|address|caption|text|message)) [to] {{alter}} [instead|please]
(with|without) (extra cheese|onion|garlic|sugar|ice|spice|the logo|the caption|the hashtag|a caption|my name)
[and] also (add|include|get|take|put) {{goods}} [too|as well]
not {{social}} [but|use|do] {{social}} [instead]
(change|edit|rewrite|replace) the (caption|text|message|title) [to|with|and say|and write] {{text}}
(say|write|put) {{text}} in the (caption|description|message|text) [instead]
the (caption|text|message) should (be|say) {{text}}
(in|the) (hindi|telugu|english|tamil|3d|2d|imax) [one|version] [instead|please|not the (hindi|english|telugu) one]
(use|switch to) the (back|front|other|main) camera [instead|please]
(evening|morning|night|afternoon|earlier|later|next) (show|one|slot|train|flight) [instead|please]
(no|not) (this one|that one|him|her|there) (the other one|the second one|the first one|the one below|the next one)
(do|send|post) it (on|from|with) (my|the) (other|second|work|personal) (account|number|page)
{{n}} (ticket|tickets|piece|pieces) (karo|kar do|chahiye|cheyyi)
(nahi|nahi nahi|vaddu) {{alter}} (wala|wali|karo|chahiye|kavali)
(bigger|smaller|larger|cheaper|better|faster|another) one [please|instead]
add {{like}}
{{when}} [instead|please|not today|only|is better]
''')
add('selfie','''
(once|after|when|as soon as) (you have|you've|you) (taken|clicked|took|click|take) (my photo|a selfie|my picture|a photo of me)
after (taking|clicking) (a selfie|my photo|my picture)
selfie (le ke|leke|lekar|khichke|click karke)
[meri] photo (le ke|leke|lekar|khichke)
''')
add('photo','''
(once|after|when|as soon as) (you have|you've|you) (taken|clicked|took|click|take) (the photo|a photo|the picture|a picture) [of {scene}]
after (taking|clicking) (a photo|the photo|the picture) [of {scene}]
photo (le ke|leke|lekar|khichke)
''')
add('post','''
(post|share|upload|put|add) (a|one|a new|my) (selfie|photo of me|picture of me|photo of {scene}|picture of {scene}|new photo|new selfie) (on|to|in) [my] {social} [story|status|feed] [(saying|with the caption|with) {text}]
''')
add('give','''
(send|forward|share) (a|one|my) (selfie|photo of me|picture of me|photo of {scene}|picture of {scene}) to {who} [on {talk}|via {talk}] [(saying|with the message) {text}]
(send|show) {who} (a|one) (selfie|photo of me|photo of {scene}|picture of {scene}) [on {talk}]
''')
add('edit','''
with {draw} [on my (head|face)|on it|on (me|top)|in the corner|around (me|us)]
''')

add('edit',f'''
(make|help) (me|us) look (good|better|nice|handsome|beautiful|pretty|cool|funny|cute|younger|older|like a king|like a queen|fair|smart|professional) [in {IT}|there|please]
(do|add|try|put) something (cool|fun|nice|creative|crazy|special|different|festive|christmassy) [to|with|on|in] [{IT}]
(can you|please|now) (edit|fix|touch up|clean up|polish|adjust) {IT} [a bit|a little|first]
(that|the) {{noun}} (is|looks) (ugly|bad|too big|too small|weird|nice but too big|not good) [remove it|make it smaller|make it bigger|change it|take it off]
(more|less) (hearts|stars|bright|colour|contrast|flowers|stickers|blur) [please]
(add|put|with) {{draw}} (and|&) {{draw}} [on (me|it|my face|the photo)]
{{draw}} [on my (head|face|eyes)|on the photo|on it|please|too|also]
{{draw}} (laga|laga do|lagao|chahiye|add karo|daalo)
(try|how about|what about|maybe) {{draw}} [instead]
(sar|mooh|chehre|aankhon) (pe|par) {{draw}} (laga do|lagao|bana do)
''')
add('give',f'''
(mail|email|whatsapp|text|dm|message|forward|send) {IT} [now|please|too|as well]
(mail|email|whatsapp|text|dm|send) {IT} to {{who}} (and|with) (say|tell (him|her|them)|write) {{text}}
let {{who}} (see|have) {IT} [on {{talk}}]
(get|pass) {IT} (to|over to) {{who}}
{{who}} (should|must|needs to) (see|get) {IT}
[also] (include|add|cc) {{who}} [too|as well]
''')
add('post',f'''
[to be] (posted|uploaded|shared|put) (on|to) [my] {{social}} [story|status]
(do|make|put) [a|an|the] {{social}} (story|post|status) [with {IT}|of {IT}] [as well|too|also|(saying|with) {{text}}]
on my {{social}} [story|status|too|as well]
{{social}} (pe|par) bhi (daal do|dalo|post karo|laga do)
[also] (on|to) {{social}} [as well|too|also]
(put|get|send) {IT} (out|up|live) on {{social}} [now|saying {{text}}]
''')
add('pause',f'''
(do|finish|continue) (the (booking|post|order|photo|selfie)|this|that|it) (later|afterwards|after this|after some time)
(leave|skip) (the (booking|post|order|photo)|this|that|it) (now|for now|for later)
(change of plans|new plan|something urgent|urgent|emergency|wait a minute|not this now|one thing first|something else first)
(before you|before) (post|send|book|do that|do this|continue)
''')
add('change',f'''
[hmm|no] not that one (the|a) (smaller|bigger|other|cheaper|next|second|first|red|blue) one
add (a|the) caption [too|first|also|{{text}}]
(with|using) the caption {{text}} [instead]
(post|send|share) it (without|with no) [the|a] (caption|text|message|hat|filter)
''')
add('resume',f'''
(now|okay now|ok now|alright now) (continue|go on|post it|finish that|do the rest|go back to it)
(you can|please) (continue|go on|carry on|finish it) [now]
(done|that's done|that is done) [now] (continue|go on|carry on)
(theek hai|ho gaya) (ab|aage) (karo|badho|continue karo)
''')

add('give','''
(send|share|forward|give) (my|the) (last|latest|newest|recent) (photo|picture|pic|screenshot|selfie) (to|with) {who} [on {talk}|via {talk}] [(saying|with the message) {text}]
(send|share|forward) {who} (my|the) (last|latest|newest) (photo|picture|screenshot|selfie) [on {talk}]
(send|share|forward) (the|that|this) (photo|picture|screenshot|selfie) [i just took] (to|with) {who} [on {talk}]
''')
add('post','''
(post|share|upload|put) (my|the) (last|latest|newest|recent) (photo|picture|pic|screenshot|selfie) (on|to) [my] {social} [story|status] [(saying|with the caption) {text}]
(post|share|upload) (the|that|this) (photo|picture|screenshot|selfie) i just took (on|to) [my] {social} [story|status]
''')

add('ask','{ask}'); add('do','{do}')
ALTER=W.w('''the second one|the first one|the third one|the last one|the other one|the blue one|the red one|the cheaper one|the cheapest|the big one|the small one|a large|a medium|the large size|the medium one|seven pm|nine thirty|the 6 pm show|the evening one|tomorrow|sunday|saturday|telugu|hindi|english|the hindi version|recliner|the back row|the middle seats|the window seat|sleeper|ac|premium|the free one|amb|pvr|inox|the nearest one|the home address|my office address|cash on delivery|upi|the new number|the other number|the front camera|the back camera|black|white|green|vegetarian|non veg|spicy|less sugar|no onions|the public one|friends only|only close friends|the story|the feed|my story|the group|private|the other photo|the older photo|the previous photo|a different photo''')
NUM=W.w('one|two|three|four|five|six|seven|eight|ten|2|3|4|5|6|a dozen|only one|just two|just one')
NOUN=W.w('crown|hat|cap|glasses|sunglasses|moustache|mustache|heart|hearts|star|stars|flower|flowers|text|words|sticker|drawing|frame|border|bow|beard|halo|horns|ears|wings|balloon|rainbow|emoji|caption|date|mask|cat|dog|butterfly|santa hat|party hat|circle|arrow|bubble|doodle|picture|logo|filter')
def text():
    r=random.random()
    if r<.72: return random.choice(W.TEXTS)
    if r<.95: return ' '.join(random.choice(W.WORDS) for _ in range(random.randint(2,7)))
    return random.choice(W.TEXTS)+' '+random.choice(W.TEXTS)
def who():
    r=random.random()
    x=random.choice(W.NAMES) if r<.5 else random.choice(W.KIN) if r<.8 else random.choice(W.GROUPS) if r<.92 else random.choice(W.HIM)
    if random.random()<.07: x+=' and '+random.choice(W.NAMES if random.random()<.6 else W.KIN)
    return x
def draw():
    r=random.random(); x=random.choice(W.THINGS)
    if r<.06: x+=' and '+random.choice(W.THINGS)
    return x
FILL={'app':lambda:('app',random.choice(W.APPS)),'social':lambda:('app',random.choice(W.SOCIAL)),'talk':lambda:('app',random.choice(W.TALK)),'shop':lambda:('app',random.choice(W.SHOP)),'tunes':lambda:('app',random.choice(W.TUNES)),
 'who':lambda:('who',who()),'text':lambda:('text',text()),'scene':lambda:('O',random.choice(W.SCENE)),'draw':lambda:('O',draw()),'noun':lambda:('O',random.choice(NOUN)),'n':lambda:('O',random.choice(NUM)),'alter':lambda:('O',random.choice(ALTER)),
 'thing':lambda:('thing',re.sub(r'^(a|an|the|some|one|two|my) ','',random.choice(W.GET+W.PLAY+W.PLACES)) if random.random()<.8 else random.choice(W.NAMES)),'tune':lambda:('thing',random.choice(W.PLAY)),'goods':lambda:('thing',random.choice(W.GET)),
 'place':lambda:('place',random.choice(W.PLACES)),'when':lambda:('when',random.choice(W.WHENS)),'like':lambda:('like',random.choice(W.LIKES)),'ask':lambda:('O',random.choice(W.ASKS)),'do':lambda:('O',random.choice(W.DO))}
TOK=re.compile(r"[()\[\]|]|\{\w+\}|[^\s()\[\]|{}]+")
_memo={}
def parse(p):
    if p in _memo: return _memo[p]
    t=TOK.findall(p); i=0
    def alt(end):
        nonlocal i
        outs=[[]]
        while i<len(t) and t[i]!=end:
            x=t[i]; i+=1
            if x=='|': outs.append([])
            elif x=='(': outs[-1].append(('one',alt(')')))
            elif x=='[': outs[-1].append(('may',alt(']')))
            else: outs[-1].append(x)
        i+=1; return outs
    r=alt(None); _memo[p]=r; return r
def walk(alts,out):
    for x in random.choice(alts):
        if isinstance(x,tuple):
            if x[0]=='one' or random.random()<.42: walk(x[1],out)
        elif x[0]=='{': s,v=FILL[x[1:-1]](); out+= [(w,s) for w in v.split()]
        else: out.append((x,'O'))
def part(kind):
    for _ in range(20):
        out=[]; walk(parse(random.choice(P[kind])),out)
        if out and len(out)<=22: return out
    return [('ok','O')]
JOIN=[('and',30),('then',10),('and then',14),(',',10),('',7),('after that',3),('aur',5),('phir',3),('also',3),('next',1),('and also',3),('once done',2),('when done',1),('and after that',2),('uske baad',2),('aur phir',2),('so',1),('ani',1),('tarvata',1),('second',1),('finally',1),('to finish',1),('and finally',1),('after posting',1),('after sending',1),('once it is posted',1),('when it is done',1),('after that is done',1),('once that is done',1),('after it',1),('later',1)]
JW=[j for j,n in JOIN for _ in range(n)]
PRE=W.w("""hey tara|tara|ok|okay|so|please|can you|could you|can you please|could you please|will you|i want you to|bro|yaar|um|uh|now|just|quickly|first|hey|listen|tara please|okay tara|okay so|alright|arre|please can you|i need you to|you know what|let's|would you|ok now|and|also|then|one more thing|hmm|actually|change of plans|well|by the way|quick|fast|jaldi|sun|suno|arey yaar|okay listen""")
POSTF=W.w("""please|for me|yaar|bro|da|na|okay|now|quickly|fast|right now|thanks|tara|ra|ji|will you|can you|jaldi|as fast as possible|asap|too|immediately""")
def plan():
    r=random.random(); c=random.choice; ch=random.choices
    if r<.42:
        k=[] if random.random()<.16 else ch(['selfie','photo','video','fetch'],[46,26,7,21])
        k+=['edit']*ch([0,1,2],[52,38,10])[0]
        k+=[ch(['post','give','keep'],[56,36,8])[0] for _ in range(ch([0,1,2],[12,74,14])[0])]
        if not k: k=['edit']
        if len(k)>1 and k[0] in('selfie','photo') and random.random()<.07: k=k[1:]+k[:1]
        return k
    if r<.58:
        n=c([2,2,2,3]); k=[ch(['open','find','play','get','call','do','give','post','ask','selfie','photo'],[24,10,12,10,8,22,12,8,4,4,3])[0] for _ in range(n)]
        if random.random()<.25: k[0]='open'
        return k
    if r<.80: return [ch(['open','find','play','get','call','do','give','post','ask','selfie','photo','video','fetch','edit','keep'],[8,8,8,10,7,14,14,10,12,7,6,3,6,16,3])[0]]
    if r<.90: return ['pause']+([] if random.random()<.3 else [ch(['open','find','play','get','call','do','give','ask','selfie','photo','edit','post'],[14,6,12,8,14,16,14,8,4,3,5,6])[0]])
    return [ch(['resume','stop','change','pause'],[26,20,42,12])[0]]
VOW='aeiou'
def slip(w):
    if len(w)<4 or random.random()>.02: return w
    i=random.randrange(1,len(w)-1); r=random.random()
    if r<.35: return w[:i]+w[i+1:]
    if r<.6: return w[:i]+w[i+1]+w[i]+w[i+2:]
    if r<.8: return w[:i]+w[i]+w[i:]
    return w[:i]+random.choice('abcdefghijklmnopqrstuvwxyz')+w[i+1:]
HEAR={'selfie':['selfy','self ie','selfi','cell fee','selfies','self'],'photo':['foto','photos','phto'],'post':['most','poste','posted','pose'],'send':['sent','sand','sends'],'draw':['drop','drawing','through'],'crown':['crowd','brown','crow'],'crop':['crap','drop'],'picture':['pictures','pitcher','picher'],'write':['right','ride'],'caption':['captain','option'],'share':['chair','shared'],'story':['stories','store'],'it':['eat','in'],'hat':['had','hut'],'then':['than','den'],'and':['an','end','in'],'whatsapp':['what sap','whats up',"what's up"],'pic':['pick','big'],'linkedin':['linking','link in','linkedin'],'take':['taking','tek'],'edit':['add it'],'blur':['blue'],'frame':['flame','frames'],'resume':['resumed'],'pause':['pose','paws','pass']}
def sentence():
    """[(word, cut, kind, slot, comma)]"""
    ks=plan(); out=[]
    if random.random()<.22: out+=[(w,'O',None,'O',0) for w in random.choice(PRE).split()]
    for i,k in enumerate(ks):
        comma=0
        if i:
            j=random.choice(JW)
            if ks[i-1]=='pause' and random.random()<.5: j=random.choice(['','and','first','and first','',',','then'])
            p=part(k)
            if p[0][0]=='with': j=''
            if j==',': comma=1
            else: out+=[(w,'O',None,'O',0) for w in j.split()]; comma=int(random.random()<.08)
        else: p=part(k)
        for n,(w,s) in enumerate(p):
            out.append((w,'B' if n==0 else 'I',k,s,comma if n==0 else 0))
    if random.random()<.14 and ks[-1] not in ('stop',) and out[-1][3]!='text': out+=[(w,'O',None,'O',0) for w in random.choice(POSTF).split()]
    # what the recogniser makes of it
    res=[]; drop=random.random()<.06
    for (w,c,k,s,m) in out:
        if drop and s=='O' and c=='I' and w in ('a','the','my','it','to','on','of') and random.random()<.5: continue
        if w in HEAR and random.random()<.035:
            for q,x in enumerate(random.choice(HEAR[w]).split()): res.append((x,c if q==0 else ('I' if c!='O' else 'O'),k,s,m if q==0 else 0))
            continue
        res.append((slip(w),c,k,s,m))
    return res
if __name__=='__main__':
    random.seed(3)
    for _ in range(26): print(' '.join((',' if m else '')+('<'+k+'> ' if c=='B' else '')+w+('' if sl=='O' else '/'+sl) for w,c,k,sl,m in sentence()))
    import time; t=time.time(); n=[sentence() for _ in range(3000)]; print('per second',round(3000/(time.time()-t)))
    for k in []: print(k,len(P[k]),'::',' // '.join(' '.join(w for w,_ in part(k)) for _ in range(4)))
