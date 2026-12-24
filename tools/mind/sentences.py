# Makes up sentences together with what every word in them stands for. All of it is invented: the patterns in wishes.txt,
# the names and titles in words.py. python sentences.py shows a few.
import os,random,re
import words as W
from words import w
HERE=os.path.dirname(os.path.abspath(__file__)); R=random
KINDS=[]; P={}
for l in open(os.path.join(HERE,'wishes.txt'),encoding='utf8'):
    l=l.strip()
    if not l or l[0]=='#': continue
    if l.startswith('== '): KINDS.append(l[3:].split()[0]); P[KINDS[-1]]=[]
    else: P[KINDS[-1]].append(l)
SLOTS=['O','app','who','text','thing','place','when','like','num','lang']
ALTER=w('''the second one|the first one|the third one|the last one|the other one|the blue one|the red one|the cheaper one|the cheapest|the big one|the small one|a large|a medium|the large size|the medium one|seven pm|nine thirty|the 6 pm show|the evening one|tomorrow|sunday|saturday|telugu|hindi|english|the hindi version|recliner|the back row|the middle seats|the window seat|sleeper|ac|premium|the free one|amb|pvr|inox|the nearest one|the home address|my office address|cash on delivery|upi|the new number|the other number|the front camera|the back camera|black|white|green|vegetarian|non veg|spicy|less sugar|no onions|the public one|friends only|only close friends|the story|the feed|my story|the group|private|the other photo|the older photo|the previous photo|a different photo''')
NUM=w('one|two|three|four|five|six|seven|eight|ten|2|3|4|5|6|a dozen|only one|just two|just one')
NOUN=w('crown|hat|cap|glasses|sunglasses|moustache|mustache|heart|hearts|star|stars|flower|flowers|text|words|sticker|drawing|frame|border|bow|beard|halo|horns|ears|wings|balloon|rainbow|emoji|caption|date|mask|cat|dog|butterfly|santa hat|party hat|circle|arrow|bubble|doodle|picture|logo|filter')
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
JOIN=[('and',30),('then',10),('and then',14),(',',10),('',7),('after that',3),('aur',5),('phir',3),('also',3),('next',1),('and also',3),('once done',2),('when done',1),('and after that',2),('uske baad',2),('aur phir',2),('so',1),('ani',1),('tarvata',1),('second',1),('finally',1),('to finish',1),('and finally',1),('after posting',1),('after sending',1),('once it is posted',1),('when it is done',1),('after that is done',1),('once that is done',1),('after it',1),('later',1)]
JW=[j for j,n in JOIN for _ in range(n)]
PRE=w("""hey tara|tara|ok|okay|so|please|can you|could you|can you please|could you please|will you|i want you to|bro|yaar|um|uh|now|just|quickly|first|hey|listen|tara please|okay tara|okay so|alright|arre|please can you|i need you to|you know what|let's|would you|ok now|and|also|then|one more thing|hmm|actually|change of plans|well|by the way|quick|fast|jaldi|sun|suno|arey yaar|okay listen""")
POSTF=w("""please|for me|yaar|bro|da|na|okay|now|quickly|fast|right now|thanks|tara|ra|ji|will you|can you|jaldi|as fast as possible|asap|too|immediately""")
VOW='aeiou'
def slip(w):
    if len(w)<4 or random.random()>.02: return w
    i=random.randrange(1,len(w)-1); r=random.random()
    if r<.35: return w[:i]+w[i+1:]
    if r<.6: return w[:i]+w[i+1]+w[i]+w[i+2:]
    if r<.8: return w[:i]+w[i]+w[i:]
    return w[:i]+random.choice('abcdefghijklmnopqrstuvwxyz')+w[i+1:]
HEAR={'selfie':['selfy','self ie','selfi','cell fee','selfies','self'],'photo':['foto','photos','phto'],'post':['most','poste','posted','pose'],'send':['sent','sand','sends'],'draw':['drop','drawing','through'],'crown':['crowd','brown','crow'],'crop':['crap','drop'],'picture':['pictures','pitcher','picher'],'write':['right','ride'],'caption':['captain','option'],'share':['chair','shared'],'story':['stories','store'],'it':['eat','in'],'hat':['had','hut'],'then':['than','den'],'and':['an','end','in'],'whatsapp':['what sap','whats up',"what's up"],'pic':['pick','big'],'linkedin':['linking','link in','linkedin'],'take':['taking','tek'],'edit':['add it'],'blur':['blue'],'frame':['flame','frames'],'resume':['resumed'],'pause':['pose','paws','pass']}
c=R.choice
N1=w('2|3|4|5|6|7|8|9|10|12|15|20|25|30|40|45|50|60|90|two|three|four|five|six|seven|eight|ten|twelve|fifteen|twenty|thirty|forty five|one')
def num():
    r=R.random(); n=c(['10','15','20','25','30','35','40','45','50','55','60','65','70','75','80','90','100','5','3','7','8','ten','twenty','thirty','forty','fifty','sixty','seventy','eighty','ninety','a hundred','zero','four'])
    return c(['half','a quarter','the maximum','full','the lowest','three quarters','medium','half way']) if r<.08 else n+(c([' percent',' percent','%',' per cent']) if r<.68 else '')
def dur():
    r=R.random(); n=c(N1)
    if r<.55: return n+' '+c(['minutes','minutes','min','mins','minute'])
    if r<.72: return n+' '+c(['seconds','seconds','sec','secs'])
    if r<.86: return n+' '+c(['hours','hours','hour'])
    return c(w('half an hour|an hour|one hour|a minute|one minute|one and a half hours|an hour and a half|half hour|a quarter of an hour|1 hour 20 minutes|two and a half minutes|2 hours 30 minutes|ek ghanta|aadha ghanta|das minute|paanch minute|pandrah minute|do minute|aidu nimishalu|padi nimishalu|oka ganta|ara ganta'))
def clock():
    h=R.randint(1,12); r=R.random()
    if r<.3: return f'{h} '+c(['am','pm','am','pm','a m','p m'])
    if r<.45: return f'{h}'
    if r<.62: return f'{h}{c([":"," "])}{c(["30","15","45","00","10","20","05"])}'+c([' am',' pm','',''])
    if r<.72: return c(['half past','quarter to','quarter past'])+' '+c(['five','six','seven','eight','nine','ten','6','7','8'])
    if r<.8: return c(['five','six','seven','eight','nine','ten','eleven','twelve'])+c([' in the morning',' in the evening'," o'clock",' at night',' thirty',' am'])
    if r<.92: return c(['subah','shaam','raat','kal subah','sham ko','dopahar'])+f' {h} baje'
    return c(['noon','midnight',f'{h} gantalaki',f'{h} baje',f'udayam {h} gantalaki',f'{h} o clock'])
def time():
    r=R.random(); t=clock()
    if r<.5: return t
    if r<.72: return t+' '+c(['tomorrow','tomorrow morning','today','on monday','on sunday','every day','on weekdays','every weekday','daily','every morning','the day after tomorrow','on saturday'])
    if r<.9: return c(['tomorrow at','tomorrow morning at','monday','kal','every day at','every weekday at','repu','daily','sunday at','weekdays at'])+' '+t
    return c(w('sunrise|early morning|early tomorrow|tomorrow morning|dawn|in 8 hours|in 20 minutes|before the sun comes up'))
def time2():
    r=R.random()
    if r<.24: return c(['in','after'])+' '+dur()
    if r<.44: return 'at '+clock()
    if r<.62: return c(['tomorrow','tomorrow at '+clock(),'tonight','today evening','tomorrow morning','today at '+clock(),'this evening','kal','kal subah','repu','shaam ko','tonight at '+clock()])
    if r<.78: return c(['on monday','on friday','next week','on sunday morning','on the 25th','on 14 march','next month','on saturday at '+clock(),'this weekend','next tuesday','on 3rd january','day after tomorrow'])
    if r<.9: return c(['every day at '+clock(),'every morning','every hour','every two hours','every sunday','every day','daily at '+clock(),'every month on the 1st'])
    return c([dur()+' baad',dur()+' mein',clock(),dur()+' later',dur()+' tarvata','after lunch','before i sleep','later today','in the evening','after some time'])
def until():
    r=R.random()
    if r<.3: return c(['for','for the next','for about'])+' '+dur()
    if r<.6: return c(['till','until','til','up to'])+' '+c([clock(),clock(),'the meeting ends','tomorrow morning','evening','i wake up','the class is over','tonight','lunch'])
    if r<.78: return 'at '+clock()
    if r<.88: return 'in '+dur()
    return c([dur()+' ke liye',clock()+' tak','for tonight','during the meeting','for the movie','from 10 to 6','while i sleep','for some time','for a while','subah tak'])
def when2(): return c([time2(),'on '+c(['friday','monday','tuesday','thursday','sunday'])+' at '+clock(),'tomorrow at '+clock(),'today at '+clock(),'on '+c(['14','25th','3rd','31st','12'])+' '+c(['march','january','december','april','of this month']),'next '+c(['monday','week','friday','month']),'kal '+clock(),'from 2 to 4','at '+clock()+' '+c(['today','tomorrow','on friday'])])
L=lambda s: (lambda x: lambda: c(x))(w(s))
RADIO=L('wifi|wifi|wifi|wi fi|bluetooth|bluetooth|bluetooth|mobile data|mobile data|data|hotspot|hotspot|personal hotspot|airplane mode|airplane mode|flight mode|flight mode|aeroplane mode|location|location|gps|battery saver|battery saver|power saving|power saver|power saving mode|dark mode|dark mode|dark theme|night mode|auto rotate|auto rotate|auto rotation|screen rotation|nfc|night light|blue light filter|eye comfort|eye comfort shield|reading mode|data saver|mobile hotspot|cellular data|low power mode')
T=lambda f,s: (lambda: (s,f()))
def sums():
    a,b=R.randint(2,999),R.randint(2,99)
    return c([f'{a} {c(["plus","minus","times","into","divided by","multiplied by","x","+","*"])} {b}',f'{b} percent of {a}',f'square root of {b*b}',f'{b} squared','half of '+str(a),f'{a} plus {b} minus {R.randint(1,50)}','three fourths of '+str(a),f'gst on {a}',f'{a} by {b}',f'2 to the power {R.randint(3,12)}',f'{b}% of {a}',f'twenty percent tip on {a}','twenty five times four','fifteen plus nineteen'])
AMT=w('50 dollars|100 dollars|20 euros|10 pounds|5 feet 8 inches|6 feet|10 miles|26 miles|100 pounds|70 kilos|98 fahrenheit|30 degrees celsius|2 litres|3 acres|1 tola|10 grams|a kilometre|12 inches|500 yen|1000 rupees|2 cups|3 teaspoons|a gallon|90 minutes|2 days|5 lakh|a million|1 crore')
UNIT=w('rupees|rupees|dollars|euros|kilometres|km|miles|centimetres|cm|feet|inches|kilos|kg|pounds|celsius|fahrenheit|litres|ml|cups|grams|square feet|metres|seconds|hours|lakhs|pounds sterling')
Q=w('''who is the president of america|who is the prime minister of india|what is the capital of australia|how tall is mount everest|how far is the moon from the earth|when did india get independence|who invented the telephone|what is the population of hyderabad|which is the largest ocean|how many states are there in india|what is the national bird of india|how long does it take to learn guitar|what causes earthquakes|why is the sea blue|how many calories are in a banana|who wrote the ramayana|when is the next solar eclipse|what is the speed of light|who is the ceo of google|how do planes fly|what is the best time to visit goa|how many bones are in the human body|who won the oscar for best actor|what happened in the news today|how much does an iphone cost|what is the fastest car in the world|which phone is best under 20000|how to lose weight fast|what are the symptoms of dengue|what is the full form of nasa|when does the ipl start|who scored the most runs|what movies are releasing this friday|what is the price of gold today|what is bitcoin worth now|how old is the universe|is pluto a planet|what does ceo stand for|who sang kesariya|who directed bahubali|which team won the world cup|what are good exercises for back pain|how many people live in china|what is the meaning of life|where is machu picchu|how does a fridge work|what is the difference between weather and climate|what is ai|what can i make with potatoes|which river is the longest|what is the salary of a software engineer|is it safe to drink tap water|how do i get rid of pimples|what should i do for a headache|when was the taj mahal built|what is the boiling point of water|what time does the bank open|is tomorrow a bank holiday|who is playing today|what is the score|did india win|how do i get a passport|when do the results come out|what is the cut off for iit|which college is best for computer science|what is trending on twitter|why are petrol prices so high|how do i renew my licence|who is the chief minister of telangana|what is today's horoscope for leo|how many overs are left|what is the dollar rate''')
PEOPLE=w('elon musk|virat kohli|narendra modi|sachin tendulkar|taylor swift|ms dhoni|prabhas|rashmika mandanna|isaac newton|apj abdul kalam|shah rukh khan|allu arjun|messi|ronaldo|samantha|pv sindhu|ratan tata|mahatma gandhi|albert einstein|rajinikanth|sundar pichai|satya nadella|mahesh babu|deepika padukone|rohit sharma|steve jobs|mr beast|the president of america|the chief minister|jensen huang')
TOPIC=w('photosynthesis|a black hole|inflation|blockchain|machine learning|recession|serendipity|gst|democracy|quantum computing|an ipo|gravity|dopamine|diabetes|cloud computing|the stock market|the french revolution|a mutual fund|ohms law|recursion|climate change|ubiquitous|ephemeral|cryptocurrency|the big bang|dna|osmosis|a leap year|the internet|penicillin|harry potter|the mona lisa|the light bulb|tesla|java|python|java script|sip|fd|an emi')
HOWTO=w('boil an egg|tie a tie|make biryani|remove a coffee stain|lose weight|learn python|apply for a passport|make cold coffee|fix a flat tyre|write a resume|cook rice|clean a laptop screen|whistle|reset a router|change my name on aadhaar|iron a shirt|stop hiccups|make paneer|tie shoelaces|get better sleep|open a bank account|make slime|fold a saree|learn english|prepare for an interview')
MATCH=w('india australia match|ipl final|world cup final|rcb csk match|cricket match|football match|match|f1 race|champions league|pro kabaddi final|india match|srh match|test match|real madrid game|world cup')
CHAT=w('''i told him yesterday but he didn't listen|what are you doing man|pass me the salt|did you eat|where did you keep the keys|come here for a second|he said he will come by five|we should leave now or we'll be late|the food is getting cold|mom is calling you downstairs|don't touch that|i was thinking about what you said|she is really good at this|that movie was so boring|how was your exam|sit down|give me that bottle|who ate my chocolate|i'll be back in five minutes|you never listen to me|are you serious|that's not what i meant|let me finish this first|he is in the other room|we went there last summer|can you close the door|the bus was so crowded today|i have so much homework|what's for dinner|you look tired|i don't know what to do about it|she got the job|they are fighting again|it's your turn to wash the dishes|okay see you tomorrow then|did you hear what happened to ravi|my back hurts|this chair is so uncomfortable|when are your exams getting over|he bought a new bike|i think it's going to be fine|tell him to come fast|so i said no and he got angry|you should have seen his face|put it on the table|is there any rice left|don't shout|the baby is awake|what time did you sleep|look at this|come on let's go|i can't believe she said that|it's not my fault|we have to finish this by friday|the teacher was absent today|hold this for me|move a little|i'm so hungry i could eat a horse|nobody told me about it|why would he do that|he always does this|let's order something after this|give it back|i already did it|wait for me|you are standing on my foot|there is no water in the tap|the fan is making a noise|have you seen my charger|i left it at home|it was raining when we came out|he is my cousin from vizag|she doesn't eat meat|we were just talking about you|i'll ask my dad|my phone fell yesterday|the shop was closed|he owes me money|that's what i told her|we can go tomorrow also|don't tell anyone|it's a long story|the train was two hours late|i need to wash my hair|who is at the door|stop hitting your sister|finish your milk|be careful it's hot|you're blocking the tv|i thought you were at work|he is not coming|my mom makes it better|this is so good|are you coming or not|i'll do it later|bring two chairs|she is sleeping|it's too spicy for me|he works in bangalore now|let me think|so what did the doctor say|give me five minutes i'm changing|tu kahan tha|khana kha liya|chal na yaar|kya hua|mujhe neend aa rahi hai|woh kal aayega|maine bola tha na|idhar aa|chai peeyega|jaldi kar late ho raha hai|kisne bola|kuch nahi hua|mummy bula rahi hai|paani de|tinnava|ekkadiki velthunnav|em chesthunnav ra|randi kurchondi|vaadu ledu|repu vastha|nenu cheppanu kada|thondaraga ra|amma pilustundi|em ayindi|neeku telusa|aagu vastunna|and then the hero jumps from the building|ladies and gentlemen welcome back to the show|subscribe to our channel for more such videos|in today's video we are going to talk about|breaking news from the capital|the government has announced a new scheme|that's a wide ball|what a shot that is a six|i will find you and i will kill you|you can't handle the truth|this episode is brought to you by|and the winner is|hello friends welcome to my channel|today we will learn about triangles|stay tuned we will be right back|the temperature of the sun is very high|he was the greatest king of his time|once upon a time there was a lion|please fasten your seat belts|the next station is ameerpet|doors will open on the left|your call is important to us|please press one for english|the number you have dialled is not reachable''')
def doit():
    r=R.random(); k=c(['torch_on','silent','dnd_on','dnd_off','switch_on','switch_off','volume_set','bright_set','media_play','open','message','inbox','weather','ring','lock','close_all','play','agenda','brighter','dimmer','vibrate','call','remind'])
    if k=='remind': return c(['remind me to '+c(TASK),'tell me to '+c(TASK),'remind me','tell me','let me know','notify me'])
    return ' '.join(x for x,_ in part(k))
TASK=w('call the bank|drink water|take my medicine|pay the rent|check the oven|submit the assignment|buy milk|call mom|water the plants|take out the trash|charge the laptop|go to the gym|book tickets|pick up the laundry|turn off the geyser|attend the meeting|wish rahul|study for the exam|stretch|walk|send the report|renew the insurance|get petrol|feed the dog|check the mail|return the library book|leave for the airport|call the plumber|bring the tiffin box|meet priya|pay the credit card bill|take the clothes out|switch off the motor|talk to my manager|apply for the internship|practice guitar|buy a gift for amma|wake up dad|lock the door|dawai lena|paani peena|gas band karna|mandulu vesukovali|amma ki call cheyali|the meeting|my appointment|the exam|my moms birthday|dads birthday|the electricity bill|rahuls wedding')
FILL.update({'num':T(num,'num'),'dur':T(dur,'when'),'clock':T(clock,'when'),'time':T(time,'when'),'time2':T(time2,'when'),'until':T(until,'when'),'when2':T(when2,'when'),'radio':T(RADIO,'thing'),
 'page':T(L('wifi|bluetooth|display|sound|battery|storage|apps|notification|notifications|location|security|privacy|accessibility|language|date and time|about phone|developer|developer options|keyboard|data usage|hotspot|nfc|vpn|wallpaper|accounts|printing|cast|default apps|airplane mode|battery saver|do not disturb|system update|sim|sim card|mobile network|lock screen|fingerprint|face unlock|screen time|digital wellbeing|internet|gesture|emergency|font|ringtone|volume|camera permission|app permission|network|google account|screen saver|backup'),'thing'),
 'day':T(L('today|tomorrow|tomorrow|on monday|this week|this weekend|the day after tomorrow|next week|tonight|kal|repu|on friday|on sunday|tomorrow morning|this evening|on the 25th|aaj|next monday|ee roju'),'when'),
 'evt':T(L("meeting with rahul|meeting|team meeting|dentist appointment|mom's birthday|team lunch|project review|exam|maths exam|interview|doctor appointment|gym|wedding|flight to delhi|standup|dinner with family|college fest|viva|party at sneha's|parents teacher meeting|haircut|call with the client|movie with friends|trip to goa|lab session|anniversary|train at 6|function at home|presentation|lunch with priya|football practice"),'text'),
 'task':T(lambda:c(TASK),'text'),'label':T(L('pasta|eggs|rice|tea|the workout|the cake|maggi|a nap|study|the pizza|the oven|the washing machine|coffee|the dal|meditation|the break|noodles|boiling eggs|the chicken|yoga'),'text'),
 'whod':T(lambda:c(W.NAMES+['amma','nanna','anna','akka','thammudu','chelli','mamayya','vaadu','amma','nanna']).split()[0]+c(['ki','ku','ki']),'who'),
 'number':T(L('98765 43210|9876543210|the number 98480 12345|1800 123 456|040 2345 6789|this number|nine eight seven six five four three two one zero'),'who'),
 'by':T(L('car|bus|train|metro|bike|foot|walk|auto|cycle|cab'),'O'),'maps':T(L('google maps|maps|the map'),'app'),
 'spot':T(L('restaurant|restaurants|petrol pump|petrol pumps|atm|hospital|hospitals|medical shop|pharmacy|coffee shop|cafes|hotel|hotels|gym|park|police station|bank|salon|supermarket|bus stop|metro station|temple|theatre|mall|tea stall|ev charging station|parking|mechanic|puncture shop|biryani place|vegetarian restaurants|ice cream shop|kirana store|bakery|dentist|clinic|xerox shop|barber|book store|chemist|toilet|gas station|places to eat|pizza place|tailor|laundry'),'thing'),
 'city':T(L('hyderabad|delhi|mumbai|bangalore|chennai|goa|london|new york|vizag|vijayawada|pune|kolkata|dubai|tokyo|paris|singapore|warangal|ooty|manali|jaipur|kochi|tirupati|america|sydney|kerala|guntur|toronto'),'place'),
 'newapp':T(L('telegram|candy crush|spotify|notion|duolingo|signal|snapchat|whatsapp business|zerodha|ludo king|subway surfers|bgmi|cred|truecaller|zoom|instagram|canva|temple run|google pay|chess|netflix|free fire|picsart|microsoft teams|photoshop|a pdf reader|a file manager|vlc|clash of clans|any video editor|a scanner app|discord|linkedin|swiggy|uber|the irctc app|chatgpt'),'app'),
 'button':T(L('login|next|submit|send|the plus|plus|search|menu|the three dots|three dots|share|ok|continue|allow|skip|done|add to cart|buy now|follow|play|heart|camera|settings|profile|back arrow|download|save|edit|delete|get started|accept all|close|cross|apply|home tab|red|confirm|sign up|the bell icon|subscribe|the pencil|attach|gallery|the arrow|start|install|update|open|cancel|yes|no|the gear icon|reply|post|the tick|english|hindi|show more|view all|see all|book now|proceed|dark|wifi|the mic|the floating button|the top right|the photo'),'thing'),
 'n':T(lambda:c(N1),'O'),'comment':T(L('nice pic|awesome|so cute|looking great|congratulations bro|love this|first|super|where is this place|wow|great video|very helpful|happy birthday|keep it up|fire|this is so funny|all the best|nice|beautiful|superb bro|thank you for this'),'text'),
 'game':T(L('chess|chess|tic tac toe|ludo|candy crush|sudoku|2048|snake|connect four|checkers|wordle|minesweeper|solitaire|temple run|subway surfers|carrom|a puzzle|the game|tetris|flappy bird|uno'),'thing'),
 'pic':T(L('a cat|a house|a sunset over mountains|a dragon|a flower|an elephant|the taj mahal|a car|a tree|a robot|ganesha|a peacock|my name in bubble letters|a rocket going to the moon|a fish|a smiley face|a village scene|a butterfly|a dog wearing a hat|a tiger|a christmas tree|a rangoli|krishna|a football|the solar system|a heart|a boat on a river|a castle|a snowman|a lion|a bird|an apple|spiderman'),'thing'),
 'lang':T(L('hindi|hindi|telugu|telugu|tamil|french|spanish|german|japanese|english|english|kannada|malayalam|marathi|bengali|gujarati|punjabi|urdu|arabic|chinese|korean|italian|russian|sanskrit|portuguese'),'lang'),
 'memo':T(L('my car is parked on level 3|buy tickets|locker number is 42|the meeting moved to friday|the plumber comes at ten|ideas for the project|call the electrician about the fan|passport is in the blue bag|rahul owes me 500 rupees|room number is 304|size 9 shoes|doctor said no sugar|the exam hall is block c|return the book by monday|kiran likes blue|the spare key is with the neighbour|assignment due on thursday|bring the id card|gaadi ka number ts 09|project topic is solar energy|page 45 to 60 for the test|rent is due on the fifth|her flight lands at 9'),'text'),
 'item':T(L('milk|eggs|bread|two kilos of onions|tomatoes|rice|shampoo|batteries|toothpaste|a birthday card|sugar and tea|bananas|dog food|detergent|notebooks|milk and eggs|milk bread and eggs|paneer|soap|chips|coffee powder|a new charger|vegetables|oil|curd|potatoes|call the bank|doodh|pyaaz|paalu|dune|interstellar|clean the room|finish the report'),'text'),
 'list':T(L('shopping|shopping|grocery|grocery|to do|todo|packing|wish|movies|reading|gift|christmas|travel|bucket|homework|work'),'thing'),
 'fact':T(L('car number is ts 09 4455|blood group is o positive|shoe size is 9|locker number is 23|flat number is 402|seat number is 14 b|bus leaves at 8 15|favourite colour is blue|roll number is 27|train is on platform 6'),'text'),
 'phrase':T(L('good night|thank you|thank you|where is the station|how much does this cost|i love you|i am hungry|please wait|happy birthday|water|see you tomorrow|help me|beautiful|sorry i am late|brother|excuse me|good morning|how are you|what is your name|i miss you|the food is very good|i do not understand|where are you going|congratulations|call a doctor|onion|butterfly|come here|have a nice day|welcome|best friend|i want water'),'text'),
 'sum':T(sums,'O'),'amount':T(lambda:c(AMT) if R.random()<.8 else str(R.randint(2,900))+' '+c(UNIT),'O'),'unit':T(lambda:c(UNIT),'O'),
 'day2':T(L("diwali|christmas|new year|new year's eve|my birthday|holi|sankranti|the exam|independence day|friday|ugadi|eid|the weekend|onam|valentine's day|december 31|summer|dussehra|raksha bandhan|the 14th|april|the holidays|ganesh chaturthi|republic day"),'O'),
 'question':T(lambda:c(Q),'O'),'person':T(lambda:c(PEOPLE),'O'),'topic':T(lambda:c(TOPIC),'O'),'howto':T(lambda:c(HOWTO),'O'),'match':T(lambda:c(MATCH),'O'),
 'brand':T(L('tata motors|reliance|infosys|apple|google|tesla|zomato|tcs|adani|nvidia'),'O'),'country':T(L('france|japan|australia|brazil|canada|india|nepal|egypt|germany|sri lanka|telangana|usa|china'),'O'),
 'yesno':T(L('a tomato a fruit|it safe to eat mushrooms raw|dogs see colour|the earth flat|aliens real|it a holiday tomorrow|the bank open on saturday|coffee bad for health|honey ever go bad|it going to be a strike tomorrow|cats like milk|humans live on mars|the shops open today|virat playing today'),'O'),
 'doc':T(L('leave application|leave letter|birthday wish|essay|caption|resignation letter|poem|speech|short story|thank you note|cover letter|complaint letter|linkedin post|invitation|love letter|paragraph|product description|apology|farewell message|wedding wish|story|letter|bio for instagram|review|good morning message|good caption|application|formal letter|speech on nature|essay on pollution|shayari|chutti ki application|quote'),'O'),
 'occasion':T(L("tomorrow|my sister's wedding|teacher's day|the farewell|my friend's birthday|christmas|diwali|independence day|the annual day|my photo|the project|two days"),'O'),
 'reason':T(L("i am sick|i have fever|i can't come tomorrow|my grandmother is not well|two days leave|i will be late|sorry for the delay|a refund|more time|the ac in my room is broken|i need a day off"),'O'),
 'money':T(L('500 rupees|2000|rs 100|two hundred rupees|1500 rupees|50 rs|paanch sau rupaye|one thousand|100 rupees|10000 rupees|500|five hundred|250 rupees|money|some money|1000 rupees|paise|dabbulu|ek hazaar|20 rupees'),'num'),
 'payapp':T(L('google pay|gpay|phonepe|paytm|phone pe|bhim|cred|amazon pay|g pay'),'app'),
 'bill':T(L('electricity|water|gas|phone|broadband|credit card|wifi|current|bijli ka|mobile|internet|light|power|house rent|emi|school fees|hostel fees|restaurant|postpaid|dth'),'O'),
 'secret':T(lambda:str(R.randint(1000,9999)),'O'),'doit':T(doit,'O'),
 'event':T(L("i reach home|i leave office|i plug in the charger|the battery is below 20|the battery goes below 15 percent|i connect my earphones|i connect to the car|it is 10 pm|i get a message from mom|the battery is full|i open youtube|i wake up|it starts raining|the alarm rings|i get to college|my phone is charging|wifi disconnects|i put in my headphones|i unplug the phone|someone calls|rahul messages me|i enter the gym|a video starts|i lock the phone|the ad comes"),'O'),
 'event3':T(L('main ghar pahunchu|charger lagau|battery kam ho|earphone lagau|main office se niklu|mummy ka message aaye|phone charge ho jaye|main youtube kholu|10 baj jaye'),'O'),
 'chatter':T(lambda:c(CHAT) if R.random()<.78 else text(),'O')})
def part(k):
    for _ in range(20):
        out=[]; walk(parse(c(P[k])),out)
        if out and len(out)<=24: return out
    return [('ok','O')]
# Hindi and Telugu orders come in a dozen endings, and people use all of them.
ENDS={'karo':'kar de|kar do|karna|kar dena|kar|karo na|kardo|kar dijiye|karo yaar|kar na','kholo':'khol de|khol do|khol|kholna|kholo na|khol dena','dikhao':'dikha de|dikha do|dikha|dikhana|dikhao na|dikhaiye','batao':'bata de|bata do|bata|batana|batao na|bataiye|bata zara','lagao':'laga de|laga do|laga|lagana|laga dena|lagao na','chalao':'chala de|chala do|chala|chalana|chala dena','bajao':'baja de|baja do|baja|bajana','bhejo':'bhej de|bhej do|bhej|bhejna|bhej dena|bhejo na','hatao':'hata de|hata do|hata|hatana|hata dena|hatao na','badhao':'badha de|badha do|badha|badhana|badha dena','daalo':'daal de|daal do|daal|daalna|daal dena|dalo','dabao':'daba de|daba do|dabana','banao':'bana de|bana do|bana|banana|bana dena','likho':'likh de|likh do|likh|likhna|likh dena','roko':'rok de|rok do|rok|rokna','lao':'la de|la do|le aao','padho':'padh de|padh do|padhna|padh ke sunao',
 'cheyyi':'chey|cheyi|chesey|cheyandi|cheseyi|cheyyandi|chei|cheyyi ra|chey please','chey':'cheyyi|cheyi|chesey|cheyandi','pettu':'pettey|pettandi|pettu ra|petteyi|pettu please','cheppu':'cheppandi|cheppu ra|cheppey|chepu','chupinchu':'chupi|chupinchandi|chupiyyi|chupinchu ra|chupinchey','veyyi':'vey|veyi|vesey|veyandi','aapu':'aapey|aapandi|aapeyi|apu','teseyi':'teesey|tesey|teeseyandi|theesey','penchu':'penchey|penchandi|penchu ra','taggichu':'tagginchu|taggincheyi|taggichey','vellu':'velu|vellandi|po|velli','hai':'he|h|hai na|hai kya','nahi':'nai|nahin|na'}
ENDS={k:w(v) for k,v in ENDS.items()}
CTX=w('''i am at the airport|my mom is calling me|we are going out tonight|it's so late already|i just got home|i am sitting in the metro|my hands are full|i'm driving right now|i am cooking|we are at a wedding|it's raining outside|i just woke up|i am about to sleep|the class is starting|i'm in a hurry|my friends are waiting|i have an exam tomorrow|the baby is sleeping|i forgot about it|i was thinking|my friend told me about this|it is very hot today|i am bored|we just landed|the movie is about to start|i'm at marine drive with rahul|my hair looks nice today|i am waiting for the bus|i have been working all day|i can't find my glasses|the power went off|i am not feeling well|my boss is here|i'm on the terrace|we have guests at home|it's my birthday today|i got a new phone|this is my first time here|i don't know how to do this|main bahar hoon|mujhe late ho raha hai|ghar pe koi nahi hai|main gaadi chala raha hoon|abhi office mein hoon|bahut bhook lagi hai|nenu office lo unnanu|naaku late avutundi|nenu bus lo unna|exam undi repu|kya yaar|dekho na|suno na''')
WHY=w('''because i'm in a hurry|my battery is low|i can't find it|he is waiting|i need it for work|it's important|i will be late|it's for my sister|i have no time|before i forget|it's urgent|i have a meeting soon|for the party|i hate this|if you can|when you get a chance|as soon as possible|warna late ho jayega|jaldi hai|mujhe jaana hai|time nahi hai|thondaraga|late avutundi|no need to ask me|and don't ask me again|that would be great|i really need it|you know what i mean|or something|and that's it|that's all''')
def vary(p):
    out=[]
    for x,s in p:
        if s=='O' and x in ENDS and R.random()<.42: out+=[(y,'O') for y in c(ENDS[x]).split()]
        else: out.append((x,s))
    return out
SMALL={'none':3.2,'know':2.2,'inside':3.2,'message':2.4,'call':1.8,'open':2.,'play':2.4,'get':2.6,'find':1.8,'edit':2.4,'post':2.2,'give':1.8,'tap':2.2,'scroll':1.8,'remind':1.8,'alarm':1.6,'switch_on':1.6,'switch_off':1.6,'change':2.4,'stop':1.2,'pause':1.6,'resume':1.2,'screen_ask':1.6,'inbox':1.6,'route':1.5,'weather':1.4,'chat':1.6,'type':1.3,'note':1.3,'clock':1.2,'sum':1.2,'fetch':1.3,'write':1.3,'rule':1.5}
ONE=[k for k in KINDS if k in P]; ONEW=[SMALL.get(k,1.) for k in ONE]
FLOW=[k for k in ONE if k not in('none','stop','pause','resume','change','rule','again','undo','sleep','help','chat','login','narrow')]; FLOWW=[{'open':9.,'play':3.,'message':4.,'call':2.,'get':3.,'find':3.,'inside':4.,'switch_on':3.,'switch_off':3.,'volume_set':2.,'silent':2.,'torch_on':1.5,'selfie':2.,'photo':2.,'post':2.,'give':2.,'alarm':2.,'remind':2.,'scroll':2.}.get(k,1.) for k in FLOW]
def plan():
    r=R.random(); ch=R.choices
    if r<.60: return ch(ONE,ONEW)
    if r<.78: return picture_plan()
    if r<.92:
        n=c([2,2,2,3]); k=ch(FLOW,FLOWW,k=n)
        if R.random()<.3: k[0]='open'
        return k
    if r<.96: return ['pause']+([] if R.random()<.25 else ch(FLOW,FLOWW))
    return ch(['resume','stop','change','pause'],[24,20,42,14])
def picture_plan():
    k=[] if R.random()<.16 else R.choices(['selfie','photo','video','fetch','screenshot'],[44,25,5,20,6])
    k+=['edit']*R.choices([0,1,2],[52,38,10])[0]
    k+=[R.choices(['post','give','keep'],[56,36,8])[0] for _ in range(R.choices([0,1,2],[12,74,14])[0])]
    if not k: k=['edit']
    if len(k)>1 and k[0] in('selfie','photo') and R.random()<.07: k=k[1:]+k[:1]
    return k
LEAD=PRE+w('please|can you|could you|can you please|hey tara|tara|ok tara|i want you to|just|so|um|okay so|now|quickly|will you|would you|hey can you|please can you|bro|listen'); TAIL=POSTF
def sentence(ks=None):
    """[(word, cut, kind, slot, comma)]"""
    ks=ks or plan(); out=[]
    if ks[0] not in('none','chat') and R.random()<.09: out+=[(x,'O',None,'O',0) for x in (c(CTX)+' '+c(['so','and','','so please','can you','','so can you','and i need you to','toh','','please','abhi','just'])).split()]
    if R.random()<(.2 if ks[0]!='none' else .04): out+=[(x,'O',None,'O',0) for x in c(LEAD).split()]
    for i,k in enumerate(ks):
        comma=0; p=vary(part(k))
        if i:
            j=c(JW)
            if ks[i-1]=='pause' and R.random()<.5: j=c(['','and','first','and first','',',','then'])
            if p[0][0]=='with': j=''
            if j==',': comma=1
            else: out+=[(x,'O',None,'O',0) for x in j.split()]; comma=int(R.random()<.08)
        for n,(x,s) in enumerate(p): out.append((x,'B' if n==0 else 'I',k,s,comma if n==0 else 0))
    if R.random()<.12 and ks[-1] not in('stop','none','chat') and out[-1][3]!='text': out+=[(x,'O',None,'O',0) for x in c(TAIL).split()]
    if ks[-1] not in('none','chat') and out[-1][3]!='text' and R.random()<.06: out+=[(x,'O',None,'O',0) for x in c(WHY).split()]
    res=[]; drop=R.random()<.07
    for (x,cu,k,s,m) in out:
        if drop and s=='O' and cu=='I' and x in('a','the','my','it','to','on','of','is') and R.random()<.5: continue
        if x in HEAR and R.random()<.03:
            for q,y in enumerate(c(HEAR[x]).split()): res.append((y,cu if q==0 else('I' if cu!='O' else 'O'),k,s,m if q==0 else 0))
            continue
        res.append((slip(x),cu,k,s,m))
    return res
if __name__=='__main__':
    import time as t0; print(len(KINDS),'kinds; without patterns:',[k for k in KINDS if k not in P],'; patterns:',sum(len(v) for v in P.values()))
    bad=set(x for v in P.values() for l in v for x in re.findall(r'\{(\w+)\}',l) if x not in FILL); print('unknown slots',bad)
    R.seed(5)
    for k in ONE: print(f'{k:12}',' // '.join(' '.join(x+('' if s=='O' else '/'+s) for x,s in part(k)) for _ in range(3))[:230])
    s=t0.time(); [sentence() for _ in range(4000)]; print('per second',round(4000/(t0.time()-s)))
