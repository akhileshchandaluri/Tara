package dev.tara.engine

import java.time.LocalDate
import java.time.LocalTime

/** Every phrasing Tara knows, grouped by what it does. Higher weights win ties. */
internal object Rules {
    private val sets = mapOf(
        "make" to "set|put|create|make|start|begin|add|keep|get|setup|set up",
        "laga" to "lagao|laga|lagana|lagado|lagaa|set|start|rakho|rakh|shuru|chalu|chalao|on|add",
        "open" to "open|launch|start|run|show|show me|go to|take me to|bring up|pull up|switch to|open up|get me into|jump to|kholo|khol",
        "kholo" to "kholo|khol|kholna|open|launch|start|chalu|chalao|chala|dikhao|dikha|chahiye",
        "show" to "show|show me|open|see|check|view|list|read|tell me|dikhao",
        "that" to "that|saying|says|to say|say|ki|:|,|-",
        "my" to "my|the|our|a|an",
        "called" to "called|named|labelled|labeled|titled|for|to",
        "play" to "chalao|chala|bajao|baja|sunao|suna|lagao|laga|play",
    )
    private val lang = Patterns(sets)

    private fun MutableList<Rule>.on(weight: Int, vararg patterns: String, build: (Caught) -> Out?) {
        for (p in patterns) add(Rule(weight, lang.compile(p), build))
    }
    private fun act(a: Act): Out = Do(listOf(a))
    private fun Caught.app(): AppName = get("a")!!
    private fun Caught.known(who: String) = who.any(Char::isDigit) || lexicon.peopleFinder.rank(who).isNotEmpty()
    /** An unknown name is still allowed, but it loses to any reading that explains the words better. */
    private fun Caught.person(a: Act, who: String): Out = Do(listOf(a), if (known(who)) 40 else -140)

    private val soonest = listOf(Choice("In 1 hour", "in 1 hour"), Choice("This evening", "this evening"), Choice("Tomorrow, 9 am", "tomorrow at 9 am"))
    private fun needWhen(lead: String) = Need(Gap("When?", soonest, lead))

    val all: List<Rule> = buildList {
        time(); people(); places(); sound(); apps(); screen(); memory(); facts(); self(); thinking(); working()
    }

    private fun Moment.clock(): LocalTime? = time?.let(LocalTime::parse)

    private fun Caught.alarm(m: Moment, label: String?): Out? {
        m.inSeconds?.let { return act(Act.Timer(it, label ?: "Alarm")) }
        val at = m.clock() ?: return Need(Gap("What time?", listOf(Choice("6:00 am", "6 am"), Choice("7:00 am", "7 am"), Choice("8:00 am", "8 am")), "alarm"))
        // A clock app rings at the next such time. For any other day, only a dated reminder is right.
        if (m.date != null && m.next(now) != Moment(time = m.time).next(now)) return act(Act.Remind(label ?: "Alarm", m, ring = true))
        return act(Act.Alarm(at.hour, at.minute, m.days, label))
    }

    private fun Caught.remind(what: String, at: Moment): Out? {
        // "remind me tomorrow to call home at 6": the second half still carries the time.
        if (at.time == null && at.inSeconds == null && at.every == null) {
            val t = Words.split(what)
            for (i in 1 until t.size) {
                val m = Times.moment(t, i, now) ?: continue
                if (m.end == t.size && m.value.time != null && m.value.date == null) {
                    val day = at.date?.let(LocalDate::parse)
                    val c = Times.clock(t, i) ?: Times.clock(t, i + 1)
                    val time = c?.let { Times.settle(it.value, now, day, Purpose.DO) } ?: m.value.clock()!!
                    return act(Act.Remind(Words.slice(what, t, 0, i), Moment(date = at.date, time = "%02d:%02d".format(time.hour, time.minute), days = at.days)))
                }
            }
        }
        val clean = what.removePrefix("to ").removeSuffix(" ki").removeSuffix(" ke liye").trim()
        if (clean.isBlank() || LOOSE.containsMatchIn(clean) || clean in setOf("at", "on", "by", "in", "for", "around", "every")) return null
        return act(Act.Remind(clean.replaceFirstChar(Char::uppercase), at))
    }

    private fun MutableList<Rule>.time() {
        on(86, "[@make] [a|an|another|new] (timer|countdown) [for|of|to|at] {d:durb} [@called {label:text}]", "timer [@laga] {d:durb}",
            "(countdown|count down) [from|for] {d:durb}", "{d:durb} [ka|ki|ke] [liye] (timer|countdown) [@laga]") { act(Act.Timer(it.long("d")!!, it.text("label"))) }
        on(86, "[@make] [a|an] {d:dur} [long] (timer|countdown) [@called {label:text}]") { act(Act.Timer(it.long("d")!!, it.text("label"))) }
        on(85, "[@make] [a|an] {label:name} timer (for|of) {d:dur}", "{label:name} timer {d:dur}") { act(Act.Timer(it.long("d")!!, it.text("label")?.replaceFirstChar(Char::uppercase))) }
        on(87, "wake me [up] in {d:dur}", "wake me [up] after {d:dur}", "{d:dur} (baad|mein|me|later) [mujhe] (uthana|utha|uthao|jagana|jaga|jagao)") { act(Act.Timer(it.long("d")!!, "Wake up")) }
        on(82, "[@make] [a|an|new|another] timer [@laga]") {
            Need(Gap("How long?", listOf(Choice("5 min", "5 minutes"), Choice("10 min", "10 minutes"), Choice("25 min", "25 minutes"), Choice("1 hour", "1 hour")), "timer"))
        }
        on(89, "(cancel|stop|end|delete|clear|remove|kill|turn off|switch off|dismiss) [the|my|all] [the|my] (timer|timers|countdown)", "(timer|timers) (cancel|stop|band|hatao|roko|off|bandh)") { act(Act.TimerControl(ClockOp.STOP)) }
        on(89, "(pause|hold|freeze) [the|my] timer", "timer (pause|roko)") { act(Act.TimerControl(ClockOp.PAUSE)) }
        on(89, "(resume|continue|unpause|restart) [the|my] timer", "timer (resume|continue)") { act(Act.TimerControl(ClockOp.RESUME)) }
        on(88, "add {d:durb} [more] to [the|my] timer", "(extend|increase) [the|my] timer [by] {d:durb}", "add {d:dur} [more]", "{d:dur} (more|extra|aur)", "give me {d:dur} more") { act(Act.TimerControl(ClockOp.ADD, it.long("d")!!)) }
        on(89, "@show [my|the] (timer|timers)", "how much time [is] (left|remaining) [on [the|my] timer]", "[timer] (time left|time remaining)", "timer (status|kitna bacha)", "kitna time (bacha|baki)", "[my] timers") { act(Act.TimerControl(ClockOp.SHOW)) }

        on(88, "[start|begin|open|run|show|launch] [the|a|my] stopwatch [start|chalu|shuru|@laga]", "start timing [me]", "time me") { act(Act.Stopwatch(ClockOp.START)) }
        on(89, "(stop|end|finish|pause) [the|my] stopwatch", "stopwatch (stop|band|roko|pause)", "stop timing") { act(Act.Stopwatch(ClockOp.PAUSE)) }
        on(89, "(reset|clear|restart) [the|my] stopwatch", "stopwatch reset") { act(Act.Stopwatch(ClockOp.STOP)) }

        on(87, "[@make] [a|an|another|new] alarm [for|at|to] {t:wake} [@called {label:text}]", "alarm [@laga] {t:wake}", "[@make] [a|an] {t:wake} alarm [@called {label:text}]",
            "{t:wake} [ka|ki|ke|ko] alarm [@laga]", "wake me [up] {t:wake}", "[get|wake] me up {t:wake}", "[mujhe] {t:wake} [mujhe] (uthana|utha|uthao|jagana|jaga|jagao)") { it.alarm(it.get("t")!!, it.text("label")) }
        on(82, "[@make] [a|an|new|another] alarm [@laga]", "wake me [up]") {
            Need(Gap("What time?", listOf(Choice("6:00 am", "6 am"), Choice("7:00 am", "7 am"), Choice("8:00 am", "8 am")), "alarm"))
        }
        on(88, "@show [my|the|all] [my] alarms", "[my|mera] alarms", "(manage|edit) [my] alarms", "alarm list") { act(Act.Alarms(ClockOp.SHOW)) }
        on(88, "snooze [the|my|this] [alarm] [for {d:durb}]") { act(Act.Alarms(ClockOp.SNOOZE)) }
        on(89, "(stop|dismiss|turn off|switch off|cancel|silence|disable|delete|remove) [the|my|this|all] [my] (alarm|alarms)", "(alarm|alarms) (band|off|stop|roko|bandh|hatao)") { act(Act.Alarms(ClockOp.STOP)) }

        on(89, "remind me [to|about|that|of] {what:text} {w:when}", "[@make] [a|an] reminder [to|for|about|that] {what:text} {w:when}", "dont let me forget [to|about|that] {what:text} {w:when}",
            "make sure i (remember|dont forget) [to|about|that] {what:text} {w:when}", "[mujhe] {what:text} (yaad dilana|yaad dila|yaad dilao|yaad karana|yaad kara) {w:when}") { it.remind(it.text("what")!!, it.get("w")!!) }
        on(90, "remind me {w:when} [to|about|that|of|ki] {what:text}", "{w:when} remind me [to|about|that|ki] {what:text}", "[@make] [a|an] reminder [for|at] {w:when} [to|about|that|for] {what:text}",
            "[mujhe] {w:when} [mujhe] {what:text} (yaad dilana|yaad dila|yaad dilao|yaad karana|yaad kara)", "[mujhe] {w:when} [mujhe] (yaad dilana|yaad dila|yaad dilao|yaad karana|yaad kara) [ki] {what:text}") { it.remind(it.text("what")!!, it.get("w")!!) }
        on(80, "{what:text} reminder {w:when}") { it.remind(it.text("what")!!, it.get("w")!!) }
        on(84, "remind me [to|about|that|of] {what:text}", "[@make] [a|an] reminder [to|for|about|that] {what:text}", "[mujhe] {what:text} (yaad dilana|yaad dila|yaad dilao)", "dont let me forget [to|about|that] {what:text}") {
            // "Remind me when I reach home" is about a place, which Tara can't notice yet.
            if (LOOSE.containsMatchIn(it.text("what")!!)) null else needWhen("remind me to ${it.text("what")}")
        }
        on(90, "remind me {w:when}", "[@make] [a|an] reminder [for|at] {w:when}") { Need(Gap("Remind you of what?", listOf(Choice("Drink water", "drink water"), Choice("Take a break", "take a break")), "${it.whole} to")) }
        on(83, "remind me", "[@make] [a|an|new] reminder") { Need(Gap("Remind you of what?", listOf(Choice("Drink water", "drink water"), Choice("Take a break", "take a break")), "remind me to")) }

        on(85, "[@make|schedule|book|new|plan] [a|an|new] event [called|named|titled|for|about|:] {title:text} {w:when} [(at|in) {place:text}]",
            "(put|add|schedule) {title:text} (on|to|in|into) [my|the] calendar [for|on|at] {w:when}", "(put|add|schedule) {title:text} {w:when} (on|to|in|into) [my|the] calendar") {
            act(Act.Event(it.text("title")!!.replaceFirstChar(Char::uppercase), it.get("w"), it.text("place")))
        }
        on(85, "[@make|schedule|book|new|plan|fix] [a|an|new] (meeting|appointment|call) with {who:text} {w:when} [(at|in) {place:text}]") {
            act(Act.Event("Meeting with ${it.text("who")}", it.get("w"), it.text("place")))
        }
        on(84, "[@make|schedule|book|new|plan|fix] [a|an|new] (meeting|appointment) [on|for|about] {w:when}") { act(Act.Event("Meeting", it.get("w"))) }
        on(78, "(schedule|plan) {title:text} {w:when}") { act(Act.Event(it.text("title")!!.replaceFirstChar(Char::uppercase), it.get("w"))) }
        on(80, "(create|add|new|make) [a|an|new] (event|meeting|appointment) [called|named|titled|for|about|:] {title:text}", "(put|add) {title:text} (on|to|in) [my|the] calendar") {
            act(Act.Event(it.text("title")!!.replaceFirstChar(Char::uppercase)))
        }
        on(79, "(create|add|new|make) [a|an|new] (event|meeting|appointment)") { Need(Gap("What is it, and when?", listOf(Choice("Lunch tomorrow 1 pm", "lunch tomorrow at 1 pm")), "add event")) }

        on(88, "(whats|what is|whats on|what is on|show|show me|check|tell me|read) [on] [my|the] (calendar|schedule|agenda|plan) [for|on|like] [{w:when}]", "[do i have|are there|got] [any] (meetings|events|plans|appointments) [on|for] [{w:when}]",
            "(what|kya) [do i have] [on|planned|happening] {w:when}", "am i (free|busy) [on] {w:when}", "[whats|what is] on {w:when}", "[my|mera] (schedule|agenda) [for|on] [{w:when}]", "{w:when} [ka|ki] (schedule|agenda|calendar|plan) [dikhao|batao]") {
            val day = it.get<Moment>("w")?.date?.let(LocalDate::parse)
            act(Act.Agenda(day?.let { d -> java.time.temporal.ChronoUnit.DAYS.between(it.now.toLocalDate(), d).toInt() }?.coerceIn(0, 366) ?: 0))
        }
        on(80, "wait [for] {d:dur}", "{d:dur} (ruko|wait)") { act(Act.Wait(it.long("d")!!)) }
        on(89, "(pause|stop) [the|my] [music|song|video|playback] for {d:dur}") { Do(listOf(Act.Media(MediaOp.PAUSE), Act.Later(Moment(inSeconds = it.long("d")), listOf(Act.Media(MediaOp.PLAY))))) }
    }

    private fun MutableList<Rule>.people() {
        on(80, "(call|ring|dial|telephone) {who:who}", "phone {who:who}", "(give|make) [a] (call|ring|buzz) to {who:who}", "give {who:who} a (call|ring|buzz)", "{who:who} ko (call|phone|ring|fone) [lagao|milao|laga|mila]",
            "{who:who} se baat (karao|karwao|karni|karo)", "{who:who} ko (phone|call) (lagao|milao|karo)") { if (it.tokens.getOrNull(1)?.low == "me") null else it.person(Act.Call(it.text("who")!!), it.text("who")!!) }
        on(82, "(call|phone|ring|dial) {who:who} (on|in|with) (speaker|speakerphone|loudspeaker|loud speaker)") { it.person(Act.Call(it.text("who")!!, speaker = true), it.text("who")!!) }
        on(83, "video call {who:who} [on whatsapp]", "(start|make) [a] video call (with|to) {who:who}", "{who:who} ko video call") { it.person(Act.Call(it.text("who")!!, video = true), it.text("who")!!) }
        on(78, "(call|phone|dial)", "make a call", "call someone", "call [lagao|karo]") { c ->
            Need(Gap("Who?", c.lexicon.people.filter { it.starred }.take(4).map { Choice(it.name, it.name) }, "call"))
        }

        on(82, "(text|message|msg|sms) {who:who} [@that] {x:text}", "(tell|ping|inform) {who:who} [@that] {x:text}", "send [a|an] (message|text|sms|msg) to {who:who} [@that] {x:text}",
            "send {who:who} (a|an) (message|text|sms|msg) [@that] {x:text}", "{who:who} ko (message|msg|sms) [bhejo|bhej|karo|kar] [ki|:] {x:text}", "{who:who} ko (bolo|bol|batao|bata|likho|kaho|bol do) [ki] {x:text}") {
            it.person(Act.Message(it.text("who"), it.words("x")), it.text("who")!!)
        }
        // Telugu puts "to" at the end of the name, "nannaku", and says "that" after the words: "vastunna ani".
        on(83, "{who:who} [ki|ku] (message|msg|sms) (pettu|pettandi|cheyyi|cheyi|chey|pampu|pampinchu|pampandi) {x:text}", "{who:who} [ki|ku] (cheppu|cheppandi) {x:text}") { it.telugu(Channel.SMS) }
        on(85, "{who:who} [ki|ku] whatsapp [lo] [message|msg] (pettu|pettandi|cheyyi|cheyi|chey|pampu|pampinchu|pampandi) {x:text}") { it.telugu(Channel.WHATSAPP) }
        on(84, "(whatsapp) {who:who} [@that] {x:text}", "send [a|an] whatsapp [message|msg|text] to {who:who} [@that] {x:text}", "{who:who} ko whatsapp [message|msg] [bhejo|bhej|karo|kar] [ki|:] {x:text}",
            "(text|message|msg|tell) {who:who} on whatsapp [@that] {x:text}", "(text|message|msg|tell) {who:who} [@that] {x:text} (on|via|through) whatsapp", "send {who:who} (a|an) whatsapp [message|msg] [@that] {x:text}",
            "(open whatsapp and|on whatsapp) (text|message|tell) {who:who} [@that] {x:text}") {
            it.person(Act.Message(it.text("who"), it.words("x"), Channel.WHATSAPP), it.text("who")!!)
        }
        on(84, "send {x:text} to {who:who} (on|via|through) whatsapp", "(open whatsapp and|on whatsapp) send {x:text} to {who:who}") { it.sent(Channel.WHATSAPP) }
        for ((name, via) in listOf("telegram" to Channel.TELEGRAM, "signal" to Channel.SIGNAL))
            on(84, "($name) {who:who} [@that] {x:text}", "(text|message|msg|tell) {who:who} on $name [@that] {x:text}", "(text|message|msg|tell) {who:who} [@that] {x:text} (on|via|through) $name") {
                it.person(Act.Message(it.text("who"), it.words("x"), via), it.text("who")!!)
            }
        for ((name, via) in listOf("telegram" to Channel.TELEGRAM, "signal" to Channel.SIGNAL)) on(84, "send {x:text} to {who:who} (on|via) $name") { it.sent(via) }
        on(79, "send {x:text} to {who:who}") { it.sent(Channel.SMS) }
        // Tara never moves money. She opens the app and the person pays there.
        on(85, "(send|pay|transfer|give) [rs|₹|rupees] {n:num} [rs|₹|rupees|bucks] to {x:name}", "pay {x:name} [rs|₹|rupees] {n:num} [rs|₹|rupees|bucks]", "(send|transfer) money to {x:name}", "pay {x:name}", "(make|do) [a] (payment|upi payment)", "upi [payment|pay]", "(scan and pay|scan to pay)") { c ->
            PAY.firstNotNullOfOrNull { id -> c.lexicon.apps.firstOrNull { it.id == id } }?.let { act(Act.Open(it.label, it.id)) }
        }
        val lines = LINES
        on(81, "(send|write|type) [a|an|new] [new|quick] (message|text|sms|msg) to {who:who}", "{who:who} ko (message|msg|sms) (bhejo|bhej|karo|bhejna hai)") { Need(Gap("What should it say?", lines, "text ${it.text("who")}")) }
        on(80, "(text|message|msg|sms) {who:who}", "send [a|an] (message|text|sms) to {who:who}", "{who:who} ko (message|msg|sms) [bhejo|bhej|karo]") {
            if (it.known(it.text("who")!!)) Need(Gap("What should it say?", lines, "text ${it.text("who")}")) else null
        }
        on(81, "whatsapp {who:who}", "send [a|an] whatsapp to {who:who}", "{who:who} ko whatsapp [karo|bhejo]", "(text|message|msg) {who:who} on whatsapp") {
            if (it.known(it.text("who")!!)) Need(Gap("What should it say?", lines, "whatsapp ${it.text("who")}")) else null
        }
        on(77, "send [a|an|new] (message|text|sms)", "(new|compose|write) [a] (message|text|sms)", "(text|message) someone", "text") { c ->
            Need(Gap("Who to?", c.lexicon.people.filter { it.starred }.take(4).map { Choice(it.name, it.name) }, "text"))
        }

        on(88, "schedule [a|an] (message|text|sms|msg) to {who:who} {w:when} [@that] {x:text}", "schedule [a|an] (message|text|sms|msg) to {who:who} [@that] {x:text} {w:when}", "(send|text|message) {who:who} {w:when} (that|saying) {x:text}") {
            Do(listOf(Act.Later(it.get("w")!!, listOf(Act.Message(it.text("who"), it.text("x"))))))
        }
        on(80, "(email|mail) {who:who} (about|regarding|on) {s:text}", "(send|write|compose|draft) [a|an|new] (email|mail) to {who:who} (about|regarding|on) {s:text}") { it.person(Act.Mail(it.text("who"), it.text("s")?.replaceFirstChar(Char::uppercase)), it.text("who")!!) }
        on(84, "(draft|write|compose|help me write) [me] [a|an] {k:name} (email|mail|letter) to {x:text}") { act(Act.Compose(it.whole)) }
        on(87, "(draft|write|compose|help me write|write up|draft up) [me|up] [a|an] [short|quick|nice|polite|formal|friendly|warm|long|professional|new|good|kind] [and|,] [short|quick|nice|polite|formal|friendly|warm|long|professional|new|good|kind] (email|mail|letter) {x:text}") { c ->
            val x = c.text("x")!!
            // "Write an email to Rahul" has nothing to write yet. It only opens the mail app.
            if (!SAYS.containsMatchIn(x)) null else {
                val m = Regex("(?i)^to (.+?) (about|regarding|on|that|saying|to say) (.+)$").find(x)
                val who = m?.groupValues?.get(1) ?: Regex("(?i)^to (.+?)\\s+(?:$ING)\\b").find(x)?.groupValues?.get(1)
                Do(listOf(Act.Compose(c.whole, who, m?.let { val (_, to, how2, rest) = it.groupValues; val said = rest.replaceFirstChar(Char::uppercase); if (how2.lowercase() in setOf("about", "regarding", "on")) Act.Mail(to, said) else Act.Mail(to, body = said) })), if (who != null && c.known(who)) 40 else 0)
            }
        }
        on(79, "(email|mail) {who:who} [@that] {b:text}", "(send|write|compose|draft) [a|an|new] (email|mail) to {who:who} @that {b:text}") { it.person(Act.Mail(it.text("who"), body = it.text("b")), it.text("who")!!) }
        on(79, "(email|mail) {who:who}", "(send|write|compose|draft) [a|an|new] (email|mail) to {who:who}") { it.person(Act.Mail(it.text("who")), it.text("who")!!) }
        on(79, "(send|write|compose|draft|new) [a|an|new] (email|mail)") { act(Act.Mail()) }
        on(78, "(write|compose|draft) [a|an|new] (email|mail) (about|regarding) {s:text}") { act(Act.Mail(subject = it.text("s")?.replaceFirstChar(Char::uppercase))) }

        on(86, "(read|check|show|show me|tell me|see|any|whats in|get) [out] [me] [any] [my|the|all] [new|unread|latest|recent] (notifications|messages|notification) [out|aloud|padho|sunao|batao]", "(do i have|are there|is there|have i got|got) [any] [new|unread] (messages|notifications|message|notification)",
            "what did i miss", "(anything|whats) new", "[mere] (notifications|notification) (padho|sunao|batao|dikhao)", "catch me up") { act(Act.Inbox(InboxOp.READ)) }
        on(87, "{who:who} [ka|ke|ki] (message|messages|msg) [padho|sunao|batao|dikhao|kya]") { if (it.known(it.text("who")!!)) act(Act.Inbox(InboxOp.FROM, it.text("who"))) else null }
        on(87, "what did {who:who} (say|send|text|message|write|reply) [me]", "(messages|message|notifications|notification|texts) from {who:who}", "(read|show|check|any|get) [me] [the|my|any] [last|latest|new] (message|messages|text|texts|notification|notifications) from {who:who}",
            "{who:who} ne kya (bola|kaha|bheja|likha)", "did {who:who} (text|message|reply|write) [me|back]") { act(Act.Inbox(InboxOp.FROM, it.text("who"))) }
        on(87, "(clear|dismiss|remove|delete|clean|clean up) [all] [my|the|of] [my|the] (notifications|notification)", "[sab|saare] (notifications|notification) (clear|hatao|saaf|band)") { act(Act.Inbox(InboxOp.CLEAR)) }
        on(85, "reply to {who:who} [@that|with] {x:text}", "{who:who} ko reply [karo|kar|bhejo] [ki|:] {x:text}") { act(Act.Reply(it.text("who"), it.words("x")!!)) }
        on(80, "reply [back]") { Need(Gap("What should it say?", lines, "reply")) }
        on(84, "reply [back] [@that|with] {x:text}") { act(Act.Reply(null, it.words("x")!!)) }
        on(90, "[copy|get|show|read|tell me|whats|what is|give me|find|paste] [me] [my|the] [last|latest|recent|new] (otp|verification code|one time password|login code|security code|one time code|sms code) [copy|batao|bata|kya|dikhao|please]", "copy [the|my] code", "code copy") { act(Act.CopyCode) }
        on(70, "share {x:text}") { act(Act.Share(it.text("x")!!)) }
    }

    private val SKY = Regex("(?i)^(the )?(moon|sun|mars|venus|mercury|jupiter|saturn|neptune|uranus|pluto|stars?|nearest star|milky way|andromeda|iss|space station|space|horizon|galaxy|planets?)$")
    private fun MutableList<Rule>.places() {
        fun way(p: String?) = p
        on(74, "(navigate|directions|direction|route|navigation|get directions|get me directions|give me directions|show me the way|show me directions|take me|how do i get|how to get|how do i go|how do i reach|how to reach|find directions|start navigation) [to|till|for|towards] {to:text}",
            "{to:text} (le chalo|le chal|chalo|jana|jaana) [hai]", "{to:text} ka rasta [dikhao|batao|dikha|bata]", "(get|take) me to {to:text}", "how far is {to:text}", "how long [will it take|does it take] to (get|reach|drive) [to] {to:text}") {
            act(Act.Directions(way(it.text("to"))!!))
        }
        // Two places far from here, or something in the sky: a question, not the start of a journey.
        on(76, "how far [away] is {a:text} from {b:text}") { c -> val a = c.text("a")!!; if (Regex("(?i)^(here|me|us|my .+|home|this place|where i am)$").matches(Names.plain(c.text("b")!!)) && !SKY.matches(Names.plain(a))) act(Act.Directions(a)) else act(Act.Ask(c.whole, or = Act.Directions(a))) }
        on(76, "how far [away] is {a:text}") { c -> if (SKY.matches(Names.plain(c.text("a")!!))) act(Act.Ask(c.whole)) else null }
        on(40, "(go|head|drive me|drop me|bring me) to {to:text}") { if (Here.points(it.text("to")!!) || INSIDE.containsMatchIn(Names.plain(it.text("to")!!))) null else act(Act.Directions(it.text("to")!!)) }
        on(68, "chalo {to:text}", "lets go to {to:text}") { act(Act.Directions(it.text("to")!!)) }
        on(75, "(drive|driving directions) [me] to {to:text}", "directions to {to:text} by (car|road)") { act(Act.Directions(it.text("to")!!, Travel.DRIVE)) }
        on(75, "(walk|walking directions|walking route|walk me) to {to:text}", "(directions|route|navigate) to {to:text} (on foot|by walk|walking)") { act(Act.Directions(it.text("to")!!, Travel.WALK)) }
        on(75, "(bike|cycle|cycling directions|biking directions|ride) to {to:text}", "(directions|route) to {to:text} by (bike|cycle|bicycle)") { act(Act.Directions(it.text("to")!!, Travel.BIKE)) }
        on(76, "[directions|route|navigate|go|get] [to] {to:text} by (bus|metro|train|public transport|transit)", "(bus|metro|train|transit) [directions|route] to {to:text}") { act(Act.Directions(it.text("to")!!, Travel.TRANSIT)) }
        on(78, "(take me|navigate|drive|drive me|get me|directions|lets go) [to] home", "ghar (chalo|le chalo|jana|jaana) [hai]") { act(Act.Directions("Home")) }

        on(75, "[find|show|show me|search|search for|any|look for|are there|is there] [a|an|the|me|any] {q:text} (near me|nearby|near here|around here|close by|closeby|around me|near by|aas paas|paas mein)", "[find|show|show me|where is|wheres|locate|search|search for] [me] [the|a] (nearest|closest|nearby) {q:text}") {
            act(Act.Place("${it.text("q")} near me"))
        }
        on(73, "(show|show me|find|search|open|look up|search for|locate) {q:text} (on|in) [the] (map|maps|google maps)", "(map|maps) [of|for|to|search] {q:text}", "show [me] [a|the] map of {q:text}") { act(Act.Place(it.text("q")!!)) }
        // "Find me a cafe" is a place, and "find me some cooking videos" is not.
        on(67, "find me {q:text}", "(find|get|show) me (some|a|any|good) {q:text}") {
            val q = SEEK.replace(it.text("q")!!, "").trim(); val kind = Regex("(?i)^(.+?) (videos?|tutorials?|photos?|pictures?|images?|wallpapers?|news)$").find(q)
            if (q.isEmpty() || Reader.isHere(it.whole)) null else if (kind != null) act(Act.Search(kind.groupValues[1], when (kind.groupValues[2].lowercase().trimEnd('s')) { "video", "tutorial" -> Site.YOUTUBE; "new" -> Site.NEWS; else -> Site.IMAGES }))
            else if (PLACES.containsMatchIn(q)) act(Act.Place(q)) else if (it.tokens.first().low == "find" && !JOB.containsMatchIn(q)) act(Act.Search(q)) else null
        }
        on(66, "(where is|wheres|where are|locate) {q:text}", "(show|show me|tell me) where {q:text} is", "{q:text} (kahan|kahaan|kidhar) [hai|par]") {
            val q = it.text("q")!!
            if (Words.split(q).firstOrNull()?.low in setOf("my", "mera", "meri", "the", "it", "this", "that") && !q.startsWith("the ", true) || q.startsWith("my ", true)) null else act(Act.Place(q))
        }
        fun Caught.sky(place: String?): Out {
            val day = get<Moment>("w")?.date?.let(LocalDate::parse)
            return act(Act.Weather(place, day?.let { java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), it).toInt() }?.coerceIn(0, 14) ?: 0))
        }
        on(84, "[whats|what is|hows|how is|show|show me|check|tell me|get] [the|todays] (weather|temperature|forecast|mausam|climate) [like|forecast|now|right now|outside|kaisa|update|report] [for] [{w:when}]", "{w:when} [ka|ki|s] (weather|mausam|forecast|temperature) [kaisa|batao]",
            "(will|is) it [going to|gonna|to] (rain|raining|snow|snowing|be hot|be cold|be sunny|hot|cold|sunny|humid) [outside|now] [{w:when}]", "do i need [an|a|my] (umbrella|jacket|raincoat) [{w:when}]", "how (hot|cold|warm) is it [outside|now]", "[{w:when}] (barish|baarish) [hogi|ho rahi|aayegi] [kya] [{w:when}]") { it.sky(null) }
        on(85, "[whats|what is|hows|how is|show|show me|check|tell me|get] [the|todays] (weather|temperature|forecast|mausam|climate) [like|forecast|report] (in|at|for|of) {p:text} {w:when}", "[whats|what is|hows|how is] [the] (weather|temperature|forecast) [like] {w:when} (in|at|for|of) {p:text}", "will it (rain|snow) (in|at) {p:text} {w:when}", "will it (rain|snow) {w:when} (in|at) {p:text}", "is it (going to|gonna) (rain|snow) (in|at) {p:text} {w:when}") { it.sky(it.text("p")) }
        on(84, "[whats|what is|hows|how is|show|show me|check|tell me|get] [the|todays] (weather|temperature|forecast|mausam|climate) [like|forecast|report] (in|at|for|of) {p:text}", "(will it|is it going to|is it gonna) (rain|snow) (in|at) {p:text}", "(is it raining|how hot is it|how cold is it) (in|at) {p:text}", "{p:text} (ka|ki) (mausam|weather|temperature) [batao|kaisa]") { it.sky(it.text("p")) }
        on(70, "{p:text} (weather|temperature|forecast)") { it.sky(it.text("p")) }
    }

    private val PAY = listOf("com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm", "in.org.npci.upiapp", "com.dreamplug.androidapp", "in.amazon.mShop.android.shopping")
    /** "And stuff" is nothing anyone looks up. */
    private fun hollow(q: String) = Words.split(q).let { w -> w.isEmpty() || w.first().low in setOf("and", "or", "aur", "ya") || w.all { it.low in Words.soft || it.low in setOf("and", "or", "stuff", "things", "thing", "something", "etc", "all", "so", "everything", "whatever") } }

    /** The words around what someone is looking for: "can you show me some funny cat videos" is about "funny cat". */
    private val SEEK = Regex("(?i)^(?:(?:can you|could you|please|hey|arre|i want to|i wanna|i want|let me|lets|let us) )*(?:(?:show|find|get|give|search for|search|look for|look up|watch|see|play|put on)(?: me| us)? )?(?:(?:some|any|a few|the|a|an) )?")
    /** Verbs that do something with a video or a picture that is already there. */
    private val DOING = Regex("^(?:(?:please|now|then|and|so|okay|ok|just|can you|could you|arre|hey) )*(?:restart|replay|download|clear|delete|remove|save|share|like|dislike|hide|report|write|post|upload|make|create|edit|add|send|close|stop|pause|mute|unmute|skip|turn|set|change|move|copy|rename|sort|filter|select|choose|crop|rotate|trim|cut|merge|convert|compress|record|reply|comment|subscribe|cast|rate|scroll|swipe|tap|click|press|forward|star|archive|mark|pin|enlarge|minimi[sz]e|maximi[sz]e|rewind)\\b")
    private val PLACES = Regex("(?i)\\b(restaurants?|caf[eé]s?|coffee|hotels?|hostels?|atms?|petrol|gas station|fuel|hospitals?|clinics?|pharmac\\w+|chemists?|medical|malls?|shops?|stores?|markets?|parks?|gyms?|salons?|parlou?rs?|schools?|colleges?|temples?|mosques?|church\\w*|stations?|airports?|bus stops?|theat\\w+|cinemas?|banks?|police|parking|librar\\w+|museums?|beach\\w*|lakes?|dhabas?|bakery|pizza|biryani|doctors?|dentists?|mechanics?|places?|near|nearby|nearest|around|closest)\\b")
    /** Pages inside apps that people ask to be taken to. Nobody drives there. */
    private val INSIDE = Regex("\\b(settings?|trending|subscriptions?|reels?|shorts?|status|stories|story|feed|profile|history|librar(?:y|ies) tab|orders?|cart|basket|checkout|wishlist|inbox|spam|trash|bin|drafts?|sent|archived?|explore|search|notifications?|messages?|chats?|comments?|playlists?|albums?|downloads?|favou?rites?|likes|saved|menu|page|tab|website|wikipedia|google|\\w+ (?:com|in|org))\\b")
    private val JOB = Regex("""(?i)\band\s+(then\s+)?(book|buy|order|send|text|tell|call|add|make|compare|give|email|post|pay|reserve|download|save)\b""")
    /** Things a text message can't carry. "Send the last photo" needs the photo, not the words. */
    private val THINGS = setOf("photo", "photos", "picture", "pictures", "pic", "pics", "video", "videos", "file", "files", "document", "screenshot", "location", "link", "contact", "money", "image", "it", "this", "that", "song", "pdf")

    /** Text as it was typed, with the punctuation that ended it. */
    private fun Caught.words(slot: String): String? {
        val v = text(slot) ?: return null
        val at = source.lastIndexOf(v)
        if (at < 0) return v
        var end = at + v.length
        while (end < source.length && source[end] in ".!?…)") end++
        return source.substring(at, end)
    }

    private val LINES get() = listOf(Choice("On my way", "I'm on my way"), Choice("Call you later", "I'll call you later"), Choice("Running late", "Running a little late"))

    /** A message asked for in Telugu. Everything has to fit, because those little words are English names and words as well. */
    private fun Caught.telugu(via: Channel): Out? {
        val said = words("x")!!.replace(Regex("(?i)\\s+ani$"), "").trim().ifEmpty { return null }; val whole = text("who")!!
        val bare = whole.replace(Regex("(?i)(?<=\\p{L}{2})\\s?(?:ku|ki)$"), ""); val who = if (known(whole)) whole else if (known(bare)) bare else whole
        return Do(listOf(Act.Message(who, said, via)), if (known(who)) 40 else if (said != words("x")!!.trim()) 20 else -60)
    }

    private fun Caught.sent(via: Channel): Out? {
        val x = text("x")!!
        val w = Words.split(x).map { it.low }
        // "Send a message to Bhavana" says who, and not yet what.
        if (Regex("^(?:(?:a|an|the|my|this|one) )?(?:(?:new|quick|short|small|text|sms|whatsapp|direct) )?(?:message|messages|msg|text|sms|whatsapp|dm|note|something|reply)$").matches(Names.plain(x))) return Need(Gap("What should it say?", LINES, (if (via == Channel.SMS) "text" else "${via.label.lowercase()}") + " ${text("who")}"))
        if (w.size <= 5 && w.last() in THINGS) return null
        if (w.size <= 3 && Numbers.read(Words.split(x), 0) != null) return null
        return person(Act.Message(text("who"), x, via), text("who")!!)
    }

    private val LOOSE = Regex("""(?i)^(when|whenever|if|once|after i|before i|as soon as|every)\b|\bevery$""")

    private val vague = setOf("music", "song", "songs", "a song", "some music", "something", "some songs", "gaana", "gaane", "koi gaana", "the music", "it", "media", "video", "the song", "the video")

    private fun MutableList<Rule>.sound() {
        on(88, "(pause|stop|halt) [the|my|this] [music|song|video|track|playback|media|audio|playing|podcast|gaana|movie|spotify|youtube]", "(turn off|switch off|kill) [the|my] (music|song|video|playback|audio|podcast)", "(music|song|video|gaana|gaane|playback) (band|roko|pause|stop|off|bandh)", "stop playing", "gaana rok") {
            if (it.tokens.size == 1 && it.tokens[0].low in setOf("stop", "halt")) null else act(Act.Media(MediaOp.PAUSE))
        }
        on(87, "(rok|roko|ruko) [do|de|dena|isko|ise]", "(video|gaana|gaane|song|music|reel|ye|yeh|isko|ise) [ko] (rok|roko|ruko) [do|de|dena]") { act(Act.Media(MediaOp.PAUSE)) }
        on(87, "(resume|unpause) (it|this|that|again)", "play it", "continue it") { act(Act.Media(MediaOp.PLAY)) }
        on(87, "(resume|unpause|continue) [the|my|playing] [music|song|video|track|playback|media|audio|podcast|gaana]", "play", "(play|start|turn on) [some|the|my] (music|song|songs|media|playback|tunes)", "(music|gaana|gaane|song|songs) (chalao|bajao|play|on|chalu|start|sunao|lagao)", "keep playing") { act(Act.Media(MediaOp.PLAY)) }
        on(89, "[play] [the] next [song|track|video|one|episode]", "skip [this|the|it] [song|track|video|one]", "(agla|dusra) (gaana|song|track) [chalao|bajao|lagao]", "change [the|this] (song|track)", "gaana badlo") { act(Act.Media(MediaOp.NEXT)) }
        on(89, "[play|go to|go back to] [the] (previous|last|prev) (song|track|video|one|episode)", "(previous|prev)", "(pichhla|pichla) (gaana|song|track) [chalao|bajao|lagao]") { act(Act.Media(MediaOp.PREVIOUS)) }
        on(88, "(fast forward|skip ahead|skip forward|forward) [a bit|{d:durb}]") { act(Act.Media(MediaOp.FORWARD)) }
        on(88, "(rewind|skip back|go back) [a bit] [in|the] (song|video|track|{d:dur})", "rewind") { act(Act.Media(MediaOp.REWIND)) }

        on(76, "(play|put on|listen to|stream|watch) {q:text} (on|in|using|from|with|par|pe) {s:site}", "{s:site} (par|pe|mein|me) {q:text} @play", "{s:site} (par|pe) @play {q:text}", "open {s:site} (and|then) (play|put on|watch) {q:text}") {
            val s = it.get<Site>("s")!!
            if (s.plays) act(Act.Play(it.text("q")!!, s)) else act(Act.Search(it.text("q")!!, s))
        }
        on(66, "(play|listen to|put on) {q:text}", "{q:text} (bajao|baja|sunao|suna|chalao|play)") {
            val q = it.text("q")!!
            if (Names.plain(q) in vague) act(Act.Media(MediaOp.PLAY)) else act(Act.Play(q.removePrefix("me ").trim()))
        }
    }

    private fun MutableList<Rule>.apps() {
        fun Caught.launch(strict: Double): Out? {
            val a = app()
            return if (Names.score(said("a"), a.label) >= strict) act(Act.Open(a.label, a.id)) else null
        }
        on(76, "@open [the|my|a] {a:app} [app|application|for me]", "{a:app} [app|application|ko] @kholo", "i want to (open|use) {a:app}") { act(Act.Open(it.app().label, it.app().id)) }
        on(70, "[the] {a:app} [app]") { c -> c.app().let { a -> if (Names.score(c.source.trim(), a.label) >= 0.97 || Names.score(c.whole(), a.label) >= 0.97) act(Act.Open(a.label, a.id)) else null } }
        on(60, "(open|show|show me|go to|launch) [the|my] {p:page}") { act(Act.Settings(it.get("p")!!)) }
        on(42, "(open|launch|start) [the|my] {x:name} [app|application]", "{x:name} (kholo|khol|open)") { act(Act.Open(it.text("x")!!)) }

        on(84, "[@open|change|manage] [the|my] {p:page} (settings|setting|options|preferences|page|menu|section|screen)", "@open [the|my] {p:page} [in|section in|page in] (settings|setting)", "(settings|setting) [for|of|:] {p:page}", "{p:page} [ki|ka] (settings|setting) [@kholo]", "(change|set) [the|my] (wallpaper|language)") {
            act(Act.Settings(it.get("p") ?: if (it.tokens.any { t -> t.low == "wallpaper" }) Page.WALLPAPER else Page.LANGUAGE))
        }
        on(88, "(keep|leave) [the|my] (screen|display) (on|awake) for {d:dur}", "[@make|change] [the|my] screen timeout [to|of] {d:dur}", "[turn] [the|my] (screen|display) off after {d:dur}") { act(Act.ScreenTimeout(it.long("d")!!.coerceIn(15, 1800))) }
        on(83, "(developer options|about phone|about this phone|network and internet|software update|system update|check for updates|default apps|data usage)") {
            val s = it.tokens.map { t -> t.low }.toSet()
            act(Act.Settings(when { "developer" in s -> Page.DEVELOPER; "about" in s -> Page.ABOUT; "network" in s -> Page.INTERNET; "default" in s -> Page.DEFAULT_APPS; "data" in s -> Page.DATA; else -> Page.UPDATE }))
        }
        on(80, "[@open] [the|my|phone|system|device|android] (settings|setting) [app|page|kholo|khol]", "[@open] (preferences|control panel)") { act(Act.Settings(Page.MAIN)) }
        on(84, "(turn|switch) (on|off) [the|my] internet", "internet (on|off|chalu|band) [karo]") { act(Act.Settings(Page.INTERNET)) }

        on(82, "[@open] [the] [app] (info|settings|details|permissions) (for|of) {a:app}", "[@open] {a:app} (info|app info|settings|permissions|details)", "force stop {a:app}") { act(Act.AppInfo(it.app().label, it.app().id)) }
        on(83, "(uninstall|delete|remove|get rid of) [the] {a:app} [app]", "{a:app} [app] [ko] (uninstall|delete|hatao)") {
            if (it.tokens.any { t -> t.low == "uninstall" || t.low == "app" } || Names.score(it.said("a"), it.app().label) >= 0.9) act(Act.Uninstall(it.app().label, it.app().id)) else null
        }
        on(76, "(install|download|get) {q:text} (from|on) [the|google] (playstore|play)", "install [the] {q:text} [app]", "(download|get) [the] {q:text} app") { act(Act.Search(it.text("q")!!, Site.PLAY_STORE)) }
        on(77, "(close|exit|quit|leave|minimize|minimise) [the|this] {a:app} [app]", "(close|exit|minimize) [the|this] app", "[is|iss|ye|yeh] app [ko] band [karo]", "{a:app} band [karo]") { act(Act.Press(Key.HOME)) }

        on(75, "(search|look|find|check|look up|search for|find me) [for] {q:text} (on|in|at|from|using|with|par|pe) {s:site}", "(search|browse|check) {s:site} (for) {q:text}", "(open|go to|launch) {s:site} (and|then|to) (search|look|find|look up|search for) [for] {q:text}",
            "{s:site} (par|pe|mein|me) {q:text} (search|dhundo|khojo|dikhao|dhoondo|dekho|find)", "(open|go to) {s:site} and find {q:text}") { c ->
            val q = c.text("q")!!; val s = c.get<Site>("s")!!; val plain = Act.Search(q, s)
            // "The cheapest" takes looking through what is there and choosing. Without a model, the search still helps.
            val app = if (Reader.ranked(q)) c.lexicon.apps.firstOrNull { it.label.equals(s.label, true) } else null
            act(if (app != null) Act.Job("find $q", app.label, app.id, plain) else plain)
        }
        // Any other app on this phone can be searched as well, by opening it and typing there.
        on(76, "(search|look|find|check|look up|search for|find me|show me|get me|look for) [for] {q:text} (on|in|at|from|using|with|inside|par|pe|mein) [the|my] {a:app} [app]", "(search|browse|check) {a:app} for {q:text}") { c ->
            val a = c.app(); val q = c.text("q")!!
            if (Names.score(c.said("a"), a.label) < .9 || Site.entries.any { s -> s.label.equals(a.label, true) || Names.plain(a.label) in s.names } || Here.points(q)) null else act(Act.Job("search for $q", a.label, a.id))
        }
        on(72, "{s:site} [search|search for] {q:text}", "{q:text} on {s:site}", "{q:text} {s:site} (par|pe) [search|dikhao]") {
            val s = it.get<Site>("s")!!
            val q = it.text("q")!!
            // "Post a story on Instagram" is work to be done there, not something to look up.
            if (Reader.isWork(q) || hollow(q)) null else if (Names.plain(q) in setOf("app", "website", "site", "com")) act(Act.Link(s.link(""))) else act(Act.Search(q, s))
        }
        on(73, "(show|show me|find|find me|search|search for|get) [me] [some|the] (photos|pictures|images|pics|wallpapers|photo|picture) of {q:text}") { act(Act.Search(it.text("q")!!, Site.IMAGES)) }
        fun Caught.look(s: Site) = SEEK.replace(text("q")!!, "").trim().let { q -> if (q.isEmpty() || Reader.isHere(whole) || tokens.first().low in setOf("open", "launch", "go") || DOING.containsMatchIn(Names.plain(whole)) || Names.plain(q) in setOf("my", "mine", "mera", "meri", "this", "that", "the", "your", "next", "previous", "last", "show", "find", "watch", "play", "search", "see", "get")) null else act(Act.Search(q, s)) }
        on(56, "{q:text} (images|photos|wallpapers)") { it.look(Site.IMAGES) }
        on(73, "(show|show me|find|find me|search|search for) [me] [some|a|the] (videos|video) (of|about|on|for) {q:text}", "(videos|video) (of|about) {q:text}", "how to {q:text} video") { act(Act.Search(it.text("q")!!, Site.YOUTUBE)) }
        on(56, "{q:text} (videos|video|tutorial)") { it.look(Site.YOUTUBE) }
        on(74, "[show|show me|whats|what is|read|get|tell me] [me] [the] [latest|todays|recent|top] news (about|on|of|in|from|for) {q:text}") { act(Act.Search(it.text("q")!!, Site.NEWS)) }
        on(56, "{q:text} (news|headlines)") { it.look(Site.NEWS) }
        on(74, "[show|show me|whats|what is|read|get|tell me] [me] [the] [latest|todays|recent|top] (news|headlines) [today|now]") { act(Act.Link("https://news.google.com")) }
        on(63, "(search|google|look up|find|search the web) [for|up]") { Need(Gap("Search for what?", emptyList(), "search")) }
        on(73, "(search|look) [on|in] {s:site} [for]") { it.get<Site>("s")!!.let { s -> Need(Gap("Search ${s.label} for what?", emptyList(), "search ${s.names.first()} for")) } }
        on(63, "(navigate|directions|route) [to]") { Need(Gap("Where to?", listOf(Choice("Home", "home")), "navigate to")) }
        on(66, "define {q:text}", "(meaning|definition) of {q:text}", "what does {q:text} mean", "{q:text} (meaning|definition)", "{q:text} ka matlab [kya]") { act(Act.Ask(it.whole, or = Act.Search("define ${it.text("q")}"))) }
        on(66, "recipe (for|of) {q:text}", "{q:text} recipe", "how [do i|to|can i] (make|cook|bake) {q:text}") { act(Act.Search("${it.text("q")} recipe")) }
        on(64, "(search|google|look up|search for|find|search the web for|web search|search online for|browse|search google for|look for|search about) [for|about|up] {q:text}", "{q:text} (search|google|dhundo|khojo|dhoondo)") {
            // "find a flight and book it" is a job, not a search.
            val q = it.text("q")!!
            // "Find out how many apps I have" asks something. Nobody looks up "out how many apps".
            if (JOB.containsMatchIn(q) || it.tokens.first().low == "find" && q.startsWith("out ", true) || DOING.containsMatchIn(Names.plain(it.whole)) || hollow(q)) null else if (Names.plain(q) in setOf("something", "something else", "anything", "another thing", "someone else", "new one")) Need(Gap("Search for what?", emptyList(), "search")) else act(Act.Search(q))
        }

        on(86, "(take|click|capture|snap|get|shoot|khicho) [a|an|my|the|some] (photo|picture|pic|photos|pictures|pics)", "(photo|picture|pic) (khicho|lo|le|click|kheecho|nikalo)", "[@open] [the|my] camera [app] [@kholo]") { act(Act.Camera(Shot.PHOTO)) }
        on(87, "[take|click|capture|open] [a|the|my] (selfie|selfie camera|front camera) [lo|le|khicho|kheecho]", "take a (photo|picture) of me") { act(Act.Camera(Shot.SELFIE)) }
        on(87, "(record|take|shoot|capture|make|start recording) [a|the|some] video", "video (record|banao|recording)", "record video") { act(Act.Camera(Shot.VIDEO)) }
        on(87, "[open|start|scan] [a|the|this|my] (qr|barcode|qr code) [code] [scan|scanner|reader|karo]", "scan [a|the|this|my] (qr|code|barcode|document|qr code)") { act(Act.Camera(Shot.SCAN)) }
    }

    private fun Caught.whole() = Words.slice(source, tokens, 0, tokens.size)
    /** The app name as said is not kept, so score against the best part of the request. */
    private fun Caught.said(@Suppress("UNUSED_PARAMETER") slot: String): String {
        val a = app()
        var best = whole()
        var top = 0.0
        for (i in tokens.indices) for (j in i + 1..minOf(tokens.size, i + 4)) {
            val s = Words.slice(source, tokens, i, j)
            val v = Names.score(s, a.label)
            if (v > top) { top = v; best = s }
        }
        return best
    }

    private fun MutableList<Rule>.screen() {
        fun key(k: Key) = act(Act.Press(k))
        on(87, "[go|go to|go back|go back to|show|open|return|return to|back to] [to] [the|my] (home screen|homescreen|home|launcher)", "home (button|screen) [press|dabao]", "minimize everything") { key(Key.HOME) }
        on(87, "[go|press|tap|hit] back", "(peeche|wapas) (jao|chalo)", "[go to] [the] previous (screen|page)", "back button", "ek step peeche") { key(Key.BACK) }
        on(87, "[show|open|see|go to] [my|the|all] (recents|recent apps|recent|app switcher|open apps|overview|running apps|recent applications)", "switch apps") { key(Key.RECENTS) }
        on(87, "(open|show|pull down|expand|see|swipe down) [the|my] (notification shade|notification panel|notification bar|notification center|notification drawer|notifications panel)", "(open|pull down) [the|my] notifications") { key(Key.NOTIFICATIONS) }
        on(87, "[open|show|pull down|expand] [the|my] (quick settings|control center|control centre|quick panel|quick toggles)") { key(Key.QUICK_SETTINGS) }
        on(87, "go to sleep", "lock [the|my|this] [phone|screen|mobile|device|it]", "(phone|screen|mobile|device) lock [karo]", "(turn|switch) off [the|my] (screen|display)", "(screen|display) (off|band) [karo]", "sleep now") { key(Key.LOCK) }
        on(88, "[take|capture|click|grab|get|save] [a|an|the] screenshot [lo|le|now|of] [this|the] [screen|page]", "screenshot (lo|le|karo|lena)", "(capture|snap) [the|my|this] screen") { key(Key.SCREENSHOT) }
        on(87, "[open|show] [the|my] power (menu|options|off menu)", "(restart|reboot|shut down|shutdown|power off|switch off|turn off) [the|my|this] [phone|mobile|device|tablet]", "(phone|mobile|device) (restart|reboot|band|off|switch off)") { c ->
            // A bare "turn off" is not a request to shut the phone down.
            if (c.tokens.none { it.low in setOf("restart", "reboot", "shutdown", "shut", "power", "phone", "mobile", "device", "tablet") }) null else key(Key.POWER)
        }
        on(87, "[open|use|enter|go to|start] [the] split screen [mode|view]", "split [the|my] screen") { key(Key.SPLIT) }

        on(70, "(tap|click|press|hit|select|choose|touch|dabao|push|tick|check|uncheck|pick|tap on|click on|press on) [on|at] {l:text}", "{l:text} (dabao|par click|pe click|par tap|pe tap|ko dabao|select karo|par press)") { c ->
            // "Check whether the train is running" is a question, not a box to tick.
            val l = c.text("l")!!
            if (Words.split(l).size > 8 || Regex("(?i)^(whether|if|when|what|why|how|who|out|for|that|with)\\b").containsMatchIn(l)) null else act(Act.Tap(l))
        }
        on(72, "(long press|hold|long tap|press and hold|tap and hold|long click|long press on|hold on) {l:text}") { if (it.text("l")!!.length > 60) null else act(Act.Tap(it.text("l")!!, hold = true)) }
        on(74, "(type|enter|write|input|fill|likho|put) {x:text} (in|into|on|in the|into the) [the] {f:name} (field|box|bar|input|column)") { act(Act.Type(it.text("x")!!, it.text("f"))) }
        on(74, "(type|enter|write|likho) {x:text} (and|then) (search|enter|submit|press enter|hit enter|go|press search)") { act(Act.Type(it.text("x")!!, submit = true)) }
        on(67, "(type|type in|enter|input|likho|dictate) {x:text}", "{x:text} (type|likho) [karo]") { act(Act.Type(it.text("x")!!)) }
        // Checked on the phone, before anything could be sent anywhere.
        on(97, "(type|type in|enter|fill|fill in|put|put in|use|send|tell|share|give) [him|her|them|it] [my|the|our] [bank|email|account|wifi|login|upi|atm|card|credit card|debit card|google|facebook|instagram|netbanking|net banking] (password|passcode|pin|pin code|otp|cvv|card number|card details|bank details|account number|security code|upi pin|mpin|username and password|login details)",
            "(type|type in|enter|fill|fill in|put|put in|use) [my|the] [bank|email|account|login|upi|atm|card] (password|passcode|pin|otp|cvv|card number|card details|upi pin|mpin) {x:text}") { act(Act.Yours("Passwords, PINs, codes and card numbers are only ever typed by you.")) }
        on(90, "(log|sign) [me] in [for me] [here|now|please]", "(login|signin|sign up|signup|register) [for me] [here|now|please]", "(log|sign) me in [to|into|on] [{x:text}]", "(log|sign) in to {x:text}", "(login|signin) (to|on|in) {x:text}") { act(Act.Yours("Signing in is something only you do. Tara can open the app for you.")) }

        // Ordinary scrolling is read word by word, in any order. See Motion.
        on(76, "next page") { act(Act.Scroll(Way.RIGHT)) }
        on(76, "previous page") { act(Act.Scroll(Way.LEFT)) }
        on(90, "[go to|play|show|show me|skip to] [the] next (reel|reels|short|shorts)", "(agla|agli) (reel|short)", "skip this (reel|short)") { act(Act.Scroll(Way.DOWN)) }
        on(90, "[go to|play|show|show me|go back to] [the] (previous|last) (reel|reels|short|shorts)", "(pichla|pichli) (reel|short)") { act(Act.Scroll(Way.UP)) }
        on(79, "(scroll|go|jump|take me|scroll up|scroll all the way) [to|all the way to|up to|back to] [the|very] (top|beginning|start) [of] [the|this] [page|list|screen]", "sabse upar [jao|chalo]", "scroll all the way up") { act(Act.Scroll(Way.TOP)) }
        on(79, "(scroll|go|jump|take me|scroll down|scroll all the way) [to|all the way to|down to] [the|very] (bottom|end) [of] [the|this] [page|list|screen]", "sabse neeche [jao|chalo]", "scroll all the way down") { act(Act.Scroll(Way.BOTTOM)) }
        on(86, "(read|say|speak) [me] [this|it|that|the screen|the page|the article|this page|this screen|this article|the answer|the message] (out loud|aloud|loudly|out loud to me|aloud to me)", "read (it|this|that|the page|the article|this article|this page) (out|to me|for me)") { act(Act.ReadScreen) }
        on(84, "drag [the] {a:text} (to|onto|into|over to|over) [the] {b:text}") { act(Act.Drag(it.text("a")!!, it.text("b")!!)) }
        on(85, "(scroll|scroll down|scroll up|keep scrolling|go down|swipe up|keep going down) (until|till) [you see|you find|i see|you reach|we reach|you get to|it says|it shows] [the] {l:text}") { act(Act.Seek(it.text("l")!!)) }
        on(77, "(scroll|scroll down|scroll up) to [the] {l:text}") { act(Act.Seek(it.text("l")!!)) }
        on(88, "(show|display|put|give me|turn on|show me) [the|me] [tap|touch|button|screen] numbers [on|on the|on my] [screen|everything|buttons]", "number (everything|the buttons|the screen|this screen)", "numbers on") { act(Act.Numbers()) }
        on(88, "(hide|remove|clear|turn off|take away) [the] [tap|screen] numbers", "numbers off") { act(Act.Numbers(Switch.OFF)) }
        on(96, "(pick up|answer|accept|receive|attend|take|lift) [the|this|that|my] [phone] (call|phone)", "(call|phone) (uthao|utha lo|receive karo|pick karo|lift cheyyi)") { key(Key.ANSWER) }
        on(96, "(end|cut|reject|decline|hang up|hang up on|disconnect) [the|this|that|my] [phone] (call|phone)", "hang up [now|please]", "(call|phone) (kaat do|kaato|cut karo|band karo|cut cheyyi)") { key(Key.HANGUP) }
        on(92, "[show|open|see|check] [me] [my|the] (recent calls|call history|call log|missed calls|last calls)") { act(Act.Settings(Page.CALLS)) }
        on(92, "update [all] [my|the] (apps|applications)") { act(Act.Settings(Page.APP_UPDATES)) }
        on(88, "(hide|close|dismiss|lower|put away|remove) [the|this|my] keyboard", "keyboard (hide|band|hatao|away|down)") { key(Key.KEYBOARD) }
        on(88, "[go|take me|switch] back to (where i was|what i was doing|the last app|my last app|the previous app|the other app)", "[go to|switch to|open] [the|my] (last|previous) app", "switch back", "pichhla app [kholo]") { key(Key.LAST_APP) }
        on(88, "[show|open|see|go to] [me] [my|the] (all apps|app drawer|apps list|all my apps|app list)") { key(Key.ALL_APPS) }
        on(82, "(point to|point at|point out|circle|highlight|point me to|underline) [the] {l:text}", "(show me|tell me) where [the] {l:text} (button|icon|option|tab|menu|switch|setting|link|field) is", "where is [the] {l:text} (button|icon|option|tab|menu|switch|link|field) [here|on this screen|on the screen]",
            "where (is|are) [the] {l:text} (on|in) (this|the) (screen|page|app)", "where do i (tap|press|click) (to|for) {l:text}") { act(Act.Point(it.text("l")!!)) }
        on(83, "where (is|are) [the] {l:text} (in|on|inside) [the] {a:app} [app]", "(point to|point at|circle|highlight|show me) [the] {l:text} [button|tab|icon] in [the] {a:app} [app]") { c -> if (Names.score(c.said("a"), c.app().label) >= .9) act(Act.Point(c.text("l")!!, c.app().label, c.app().id)) else null }
        on(95, "(copy|get|grab|extract|take|scan|pull|read|give me) [me] [out] [all] [the] (text|words|writing|letters|writings) [that is|thats|which is|written] (in|from|on|of|out of|off) (this|the|that|my) [open|last|whole] (picture|photo|image|pic|pics|screenshot|poster|sign|board|page|scan|document|card|menu|bill|receipt|slide|notes|book|screen)",
            "(copy|extract|scan) [the|all] [the] (text|words|writing) [here|in it|from it|from here|on it|from that|from this]", "(what|whats) [does|is] (this|the|that) (picture|photo|image|pic|screenshot|poster|sign|board) (say|written)", "(whats|what is|what) [is] written (here|in this|on this|there|in the picture|on it) [picture|photo|image|pic|poster|sign|board|screenshot]",
            "(read|scan) (this|the|that) (picture|photo|image|pic|poster|sign|board|bill|receipt|menu card|visiting card)", "turn (this|the) (picture|photo|image|pic|screenshot) into text", "[picture|photo|image] to text") { act(Act.Letters) }
        on(84, "(read|read out|speak|read aloud) [out] [me] [the|this|my|whats on|whats on the|whats on my] (screen|page|article|this|text|it) [aloud|out loud|to me|out|for me]", "(whats|what is|what does it say) on [my|the|this] (screen|page)", "(screen|page) padho [karo]", "read this [aloud|out|to me]", "describe [the|this|my] screen") { act(Act.ReadScreen) }
    }

    private const val ING = "asking|saying|telling|inviting|thanking|explaining|requesting|apologising|apologizing|congratulating|informing|confirming|complaining|suggesting|reminding|offering|declining|accepting|to say|that says"
    private val SAYS = Regex("(?i)\\b(about|regarding|$ING|for|that|on)\\b")
    private const val GAMES = "chess|checkers|draughts|ludo|ludo king|sudoku|2048|tic tac toe|tictactoe|tic tac|noughts and crosses|xo|connect four|connect 4|four in a row|minesweeper|solitaire|carrom|snake|wordle|reversi|othello|gomoku|candy crush|candy crush saga|snakes and ladders|bubble shooter|mahjong|crossword|word search|wordscapes|memory game|sliding puzzle|jigsaw|angry birds|subway surfers|temple run|flappy bird|hill climb racing|8 ball pool"

    /** Things that take looking at the screen and working there. */
    private fun MutableList<Rule>.working() {
        val yourself = "[for me|yourself|by yourself|on your own|automatically|on my behalf|against the computer|with the computer|now|please]"
        fun Caught.game(hint: Boolean = false): Out {
            val said = text("g") ?: return act(Act.Game(hint = hint))
            // "Chess" means whichever chess app is on this phone.
            val app = lexicon.apps.filter { a -> Names.plain(a.label).let { it == Names.plain(said) || " $it ".contains(" ${Names.plain(said)} ") } }.minByOrNull { it.label.length }
            return act(Act.Game(app?.label ?: said.replaceFirstChar(Char::uppercase), app?.id, hint))
        }
        on(79, "play [a|the|some|me] [game of|round of|match of|game] {g:text} $yourself", "(start|open and play) [a|the] [game of|round of|new game of] {g:text} $yourself", "{g:text} (khelo|khel|khelna) [mere liye]") { c -> if (GAME.matches(Names.plain(c.text("g")!!))) c.game() else null }
        on(91, "(play|finish|win|beat|continue|complete) (this|the|my) (game|level|round|match|puzzle|board|stage) $yourself", "play (this|it|the game) (for me|yourself|by yourself|on your own|automatically|on my behalf)", "play (for me|yourself|by yourself)", "(yeh|ye|is) game (khelo|khel do)", "game khelo", "mere liye khelo",
            "(make|play|take) (my|the|a|your) (next move|move|turn)", "beat (the computer|this|it|him|her|them)", "win (this|it) [for me]", "solve (this|the) (puzzle|sudoku|game|level|maze|board)", "take over the game") { it.game() }
        on(92, "what (should|do|can) i (play|move) [next|here|now]", "(whats|what is) [the|my] (best|next|right|winning) move [here|now]", "[the|show me the|suggest the|find the] (best|next) move [here|now|please]", "(suggest|show|give|find) [me] (a|the) [best|good|next] move", "[give me|show me|i need] [a] hint", "help me with (this|my) move") { it.game(hint = true) }
        on(77, "(play|beat|win) {a:app} (for me|yourself|by yourself|automatically|on your own|on my behalf)") { c -> act(Act.Game(c.app().label, c.app().id)) }

        val pen = "(draw|sketch|doodle|paint|illustrate)"
        on(81, "$pen [me] {x:text} (here|on this canvas|on the canvas|on canvas|on this|in this app|on this page|on this screen|on the screen)") { act(Act.Draw(it.text("x")!!, here = true)) }
        on(73, "$pen [me] {x:text}", "(make|create) [me] [a] (drawing|sketch|doodle) of {x:text}") { act(Act.Draw(it.text("x")!!)) }

        val eye = "[(watch|keep an eye on|keep watching|monitor|look at) [the|this|my] [screen|page|it|video|app] (and|then|,)]"
        on(84, "$eye (tell|notify|alert|warn|ping|inform) me [here] (when|once|if|as soon as) {x:text}", "$eye let me know (when|once|if|as soon as) {x:text}", "(watch|wait|look out|keep an eye out) for {x:text}", "(watch|wait) (until|till) {x:text}") { c ->
            val x = c.text("x")!!.trimEnd('.'); val bare = Regex("(?i)^(it['’]?s|it is) ").replace(x, "")
            val t = Words.split(bare); val at = Times.moment(t, 0, c.now)?.takeIf { it.end == t.size }?.value
            if (at == null) act(Act.Watch(x)) else at.time?.let { act(Act.Remind("It's ${Say.time(LocalTime.parse(it))}", at)) }
        }
        on(93, "[always|automatically|auto] skip [all|the|my] [youtube|video] ads [automatically|for me|always|on youtube|in youtube|on my own]", "(always|automatically|auto) skip ads on youtube") { c ->
            val yt = c.lexicon.apps.firstOrNull { it.id == "com.google.android.youtube" }
            act(Act.Automate(Trigger.Seen("Skip ad", yt?.label, yt?.id), listOf(Act.Tap("Skip ad")), c.whole))
        }

        on(92, "what did i just (see|read|watch|look at|open|get)", "what was that [about]", "what was (on|there on) [the|my] [last] screen [a moment ago|just now|before|earlier]", "what was i (doing|looking at|reading|watching) [before|earlier|just now|a moment ago]",
            "what did (that|the|this last) [last] (message|popup|pop up|notification|error|dialog|page|screen|ad|banner|warning) say", "what (disappeared|just disappeared|just happened|just popped up)") { act(Act.Ask(it.whole, About.EARLIER)) }

        on(91, "(from now on|in future|in the future|for next time|keep in mind|remember for next time|remember from now on|whenever i ask you) [,|that|to|:] {x:text}", "(keep in mind|dont forget) that {x:text}") { act(Act.Learn(it.text("x")!!)) }
        on(91, "remember [that] {x:text}") { c -> val x = c.text("x")!!.replace(Regex("\\s+"), " "); if (Regex("(?i)^(i|we)(['’]?m| am|['’]?re| are)? ?(like|love|hate|prefer|want|dont|don['’]t|never|always|usually|use|speak|live|work|study|allergic|vegetarian|vegan|diabetic|left[- ]handed|a|an|from|not)\\b").containsMatchIn(x)) act(Act.Learn(x)) else null }
        on(76, "in {a:app} [app] [,|:] {x:text}") { c -> if (Names.score(c.said("a"), c.app().label) >= .9 && c.text("x")!!.contains(' ')) act(Act.Job(c.text("x")!!, c.app().label, c.app().id)) else null }
        on(76, "on (this|the) (screen|page) [,|:] {x:text}") { act(Act.Job(it.text("x")!!)) }
    }
    private val GAME = Regex(GAMES)

    /** How a message can sound. A fixed list, because "make it purple" is about something else. */
    private val TONES = """polite politer formal casual friendly friendlier professional funny funnier clear clearer nice nicer better short shorter long longer simple simpler concise brief detailed confident persuasive warm warmer respectful
        assertive excited romantic sarcastic natural cheerful neutral serious kind kinder sweet sweeter urgent soft softer strong stronger harsh human smart smarter interesting positive calm calmer grateful sorry apologetic""".split(Regex("\\s+")).toSet()

    /** Things only a model can do well, but where the phone knows exactly which text is meant. */
    private fun MutableList<Rule>.thinking() {
        val sum = "(summarise|summarize|summary of|sum up|recap|tldr|give me a summary of|give me the gist of|gist of|explain|simplify)"
        val page = "(screen|page|article|chat|conversation|thread|email|mail|post|document|pdf|website|site|text|message|story|recipe|error|video)"
        fun ask(about: About): (Caught) -> Out? = { act(Act.Ask(it.whole, about)) }
        on(92, "$sum [all] [my|the|these|todays] [new|unread|latest|recent] (notifications|messages|texts|inbox|alerts|chats)", "(whats|what is|is there|any|anything) [there] (important|urgent) [in|from|among] [my|the|these|todays] [notifications|messages|texts|inbox]",
            "[any] (important|urgent) (notifications|messages|texts)", "(notifications|messages) ka summary [do|batao|bata do]", "(do i need to|should i) (reply|respond) to (anyone|anything|someone)", build = ask(About.INBOX))
        on(91, "$sum [the|this|my|on] [the|this|my] $page [for me|in short|simply|in simple words|to me]", "$sum (this|it) [for me|in short|simply|in simple words|to me|like im five]", "tldr", "(whats|what is|what does) this [$page] (about|mean|say|saying)", "what am i looking at", "whats (going on|happening) (here|on my screen|on this screen)",
            "is this [$page] (true|real|safe|legit|genuine|fake|spam|a scam|scam|correct|right)", "(is this|is it) a scam", "(iska|is|yeh|ye) (matlab|screen|page) [ka] [kya|summary|matlab] [hai|batao]", "translate [the|this|my] $page (to|into|in) {l:lang}", "translate (this|it) (to|into|in) {l:lang}", "(answer|solve) (this|this question|the question|it)", build = ask(About.SCREEN))
        on(92, "$sum [what] [is|i] [on|in|copied|just copied] [my|the] [clipboard|copied text]", "(whats|what is) on my clipboard about", "translate (what i copied|the copied text|my clipboard) (to|into|in) {l:lang}") { c ->
            if (Regex("clipboard|copied").containsMatchIn(c.whole.lowercase())) act(Act.Ask(c.whole, About.CLIP)) else null }

        val mine = "(this|it|that|my message|my text|the message|the text|my reply|my email|what i wrote|what i typed|what ive written|this message|this text|this email)"
        on(91, "(fix|correct|check|clean up) [the|my|this|all] [the|my] (grammar|spelling|spellings|typos|punctuation|english|mistakes|spelling mistakes|grammar mistakes) [in|of|here] [$mine]", "(proofread|autocorrect) [$mine]", "correct (my message|my text|what i wrote|what i typed|this message|this text)") { act(Act.Rewrite("Fix the spelling and grammar")) }
        on(91, "(make|rewrite|turn|change|write) $mine [sound|to|to be|to sound|in|into] [a|an] [bit|little|lot] [more|much|less] {x:word} [tone|way|style|language]", "(sound|be) [a bit|a little] more {x:word}") { c -> c.text("x")?.lowercase()?.takeIf { it in TONES }?.let { tone -> act(Act.Rewrite(when (tone) {
            "shorter", "short", "concise", "brief" -> "Make it shorter"; "longer", "long", "detailed" -> "Make it longer"; else -> "Make it ${if (Regex("less (formal|serious|harsh|casual)").containsMatchIn(c.whole.lowercase())) "less $tone" else if (tone.endsWith("er")) tone else "sound $tone"}" })) } }
        on(91, "(shorten|expand|rephrase|reword|paraphrase|rewrite|improve|polish|simplify) (my message|my text|the message|the text|my reply|my email|what i wrote|what i typed|this message|this text|this email|this|it)", "(shorten|expand|rephrase|reword|paraphrase|improve|polish) [my] writing") { c ->
            act(Act.Rewrite(when (c.whole.trim().substringBefore(' ').lowercase()) { "shorten" -> "Make it shorter"; "expand" -> "Make it longer"; "simplify" -> "Make it simpler"; "improve", "polish" -> "Make it read better"; else -> "Say it in other words" })) }
        on(93, "translate (my message|my text|my reply|my email|what i wrote|what i typed) (to|into|in) {l:lang}", "(write|put|say) (this|it|my message|what i wrote) in {l:lang}", "(make|turn) $mine [into|in] {l:lang}") { act(Act.Rewrite("Translate it into ${Say.language(it.text("l")!!)}")) }

        on(90, "(draft|suggest|write|compose|think of|give me|help me write|generate) [me] [a|an|some|the] [good|nice|polite|quick|short|smart] (reply|response|answer|replies) [to|for] {who:who} [@that|to say|that says|telling them] {x:text}", "(draft|suggest|write|compose|help me) [a|the] reply to {who:who} [@that] {x:text}") { act(Act.Draft(it.text("who"), it.text("x"))) }
        on(91, "(draft|suggest|write|compose|think of|give me|help me write|generate) [me] [a|an|some|the] [good|nice|polite|quick|short|smart] (reply|response|answer|replies) (to|for) {who:who}", "(what|how) (should|do|can) i (reply|say|respond|answer) (to|back to) {who:who}", "help me (reply|respond) to {who:who}", "{who:who} ko kya (reply|jawab) (karu|du|doon|karun|dun)") { act(Act.Draft(it.text("who"), null)) }
        on(90, "(draft|suggest|write|compose|think of|give me|help me write|generate) [me] [a|an|some|the] [good|nice|polite|quick|short|smart] (reply|response|answer|replies)", "(what|how) (should|do|can) i (reply|say back|respond|answer)", "help me (reply|respond)", "kya (reply|jawab) (karu|du|doon|karun|dun)") { act(Act.Draft(null, null)) }
    }

    private fun MutableList<Rule>.memory() {
        fun String.tidyList() = lowercase().removePrefix("my ").removePrefix("the ").trim().let { if (it in setOf("", "the", "my", "a", "our", "that")) "shopping" else it }
        on(86, "(add|put|include|jot) {x:text} (to|on|in|into|onto) [my|the|our] {l:name} list", "[meri|mera|my] {l:name} list (mein|me|par) {x:text} (daalo|dalo|daal|add|jodo|likho|likh)") { act(Act.Note(it.text("x")!!, it.text("l")!!.tidyList())) }
        on(85, "(add|put) {x:text} (to|on|in) [my|the] (list|notes)") { act(Act.Note(it.text("x")!!, if (it.tokens.any { t -> t.low == "list" }) "shopping" else null)) }
        on(86, "(show|read|open|view|check|whats on|what is on|see|whats in|show me|read me) [me] [my|the|our] {l:name} list", "[my|the|our] {l:name} list [dikhao|padho|batao]") {
            val l = it.text("l")!!.tidyList()
            if (l in setOf("a", "to", "contact", "app")) null else act(Act.Notes(l))
        }
        on(85, "(show|read|view|see|check|find|show me|list) [me] [my|all|the] [my|saved] (notes|note)", "[my|mere] notes [dikhao|padho]", "what did i (note|write) down") { act(Act.Notes()) }
        on(83, "(note|note down|jot down|jot|write down|make a note|take a note|save a note|add a note|new note|create a note|remember|note that|keep in mind|take down) [that|to|of|saying|:|,|ki|about] {x:text}", "{x:text} (note|likh lo|likh le|yaad rakhna|yaad rakho|note kar lo|note karo)") {
            act(Act.Note(it.text("x")!!.replaceFirstChar(Char::uppercase)))
        }
        on(82, "(make|take|save|add|new|create|write) [a|new] note", "note [karo|down]") { Need(Gap("What should I note down?", emptyList(), "note")) }
        on(87, "(remove|delete|take|cross|strike|tick|check) [off] {x:text} (from|off) [my|the|our] {l:name} list", "[meri] {l:name} list se {x:text} (hatao|nikalo|remove)") { act(Act.Forget(it.text("x"), it.text("l")!!.tidyList())) }
        on(87, "(clear|empty|delete|erase) [my|the|all|our] [of] [my|the] {l:name} list") { act(Act.Forget(null, it.text("l")!!.tidyList())) }
        on(88, "(clear|delete|erase|remove) [all] [of] [my|the] notes") { act(Act.Forget()) }
        on(86, "(delete|remove|forget|erase) [the|my|that] [last|latest] note") { act(Act.Forget("last")) }
        on(84, "(delete|remove|forget) [the|my] note (about|saying|on) {x:text}") { act(Act.Forget(it.text("x"))) }
        on(72, "copy {x:text} [to [the|my] clipboard]") { if (it.text("x")!!.lowercase() in setOf("this", "that", "it", "this text", "this page", "the text")) null else act(Act.Copy(it.text("x")!!)) }
        on(80, "translate {x:text} (to|into|in|mein) {l:lang}", "(how do you say|how do i say|how to say|say|what is|whats) {x:text} in {l:lang}", "{x:text} ko {l:lang} mein (translate|bolo|batao|kya bolte|kehte)", "{l:lang} (translation of|for|mein) {x:text}") { act(Act.Translate(it.text("x")!!, it.text("l")!!)) }
    }

    private fun MutableList<Rule>.facts() {
        fun tell(f: Fact) = act(Act.Tell(f))
        on(86, "[whats|what is|hows|how is|show|show me|check|tell me|check] [my|the|phone] battery [level|percentage|status|life|percent|left|health|charge|now]", "how much (battery|charge|power|juice) [is|do i have|have i got] [left|remaining|there]", "battery kitna [hai|bacha|percent|bachi]", "[kitna|kitni] battery [bacha|bachi|hai]",
            "is [my|the|it] [phone] charging", "am i charging", "charge kitna [hai]", "phone kitna charge [hai|hua]") { tell(Fact.BATTERY) }
        on(86, "how much (storage|space|disk space|storage space) [is|do i have|have i got] [left|free|remaining|available|there]", "[whats|show|check] [my|the] (storage|free space|available storage|storage space|disk space) [left|status|used|free]", "storage kitna [hai|bacha|free]", "am i running out of (space|storage)") { tell(Fact.STORAGE) }
        on(86, "how much (ram|memory) [is|do i have] [left|free|used|available|in use]", "[whats|show|check] [my|the] (ram|memory) [usage|status|free|used]", "free (ram|memory)") { tell(Fact.MEMORY) }
        on(87, "[whats|what is|tell me|check] [the|current] time [now|right now|please|is it|kya|here]", "what time is it [now|right now|here]", "time kya (hua|ho raha) [hai]", "(kitne|kitna) (baje|baja|time) [hain|hai|hua]", "current time") { tell(Fact.TIME) }
        on(87, "[whats|what is|tell me|check] [the|todays|current] (date|day) [today|now|is it|please]", "[what|which] (day|date) [is] [it|today] [today]", "what is today", "aaj [kya|kaun sa|konsa|kaunsa] (date|din|tareekh|tarikh|day) [hai]", "todays date", "what is todays (date|day)") { tell(Fact.DATE) }
        on(85, "am i (online|connected|offline) [to the internet]", "is [the|my] (internet|network|connection) (working|on|ok|up|down)", "[whats|what is] my ip [address]", "[which|what] (wifi|network) am i on", "(network|internet|connection) status", "do i have (internet|signal)") { tell(Fact.NETWORK) }
        on(85, "(what|which) (phone|device|model) is this", "[what|which] android version [is this|do i have|am i on|is it]", "[what|which] (android version|version of android|android) (is|does) [this|my|the] [phone|device] (on|running|run|have|using|use)", "[what|which] (android version|version of android|android) [do|am] (i|we) (have|on|running|run|using|use)", "(device|phone|system) (info|information|details|model)", "about (my|this) (phone|device)") { tell(Fact.DEVICE) }
        on(85, "uptime", "how long has [my|the|this] (phone|device) been (on|running)", "when did i last restart") { tell(Fact.UPTIME) }
        on(93, "what did you [just] do [now|just now|today|for me]", "what have you (done|been doing) [today|so far|for me|lately]", "why did you do (that|this|it)", "why did (that|this|it) happen", "what was that for", "what (did|have) you (change|changed)", "[show] [me] what you (did|have done) [today]") { tell(Fact.DEEDS) }
        on(90, "when is my [next] alarm", "[whats] [my] next alarm", "what time is my [next] alarm [set for]", "when will [my|the] alarm (ring|go off)", "agla alarm [kab|kitne baje] [hai]", "do i have [an|any] alarm [set]", "is my alarm (on|set)") { tell(Fact.NEXT_ALARM) }
        on(88, "(what|which) song is (this|playing|it) [now]", "(whats|what is) playing [now|right now]", "[whats] [the] (current|this) (song|track)", "name of [this|the] song", "(kaunsa|konsa|kaun sa) gaana [hai|chal raha hai|baj raha hai]", "who (sings|is singing) this") { tell(Fact.NOW_PLAYING) }
        on(86, "(whats|what is|check|show) [my|the] volume [level|at]", "how loud is [my|the|it] [phone]") { tell(Fact.VOLUME) }
        on(88, "is [the|my] {r:radio} [turned|switched] (on|off|enabled|connected|disabled|working)", "[whats|check|show] [my|the] {r:radio} status", "[kya] {r:radio} (on|off|chalu|band) hai [kya]") { c ->
            // "wifi on hai kya" asks. "wifi on karo" tells, and is read elsewhere.
            if (c.tokens.any { it.low in setOf("is", "status", "kya", "?") }) act(Act.Tell(Fact.RADIO, c.get("r"))) else null
        }
        on(88, "[flip|toss|throw] [a|the] coin [toss|flip]", "heads or tails", "sikka (uchalo|ucchalo|phenko)") { act(Act.Chance(ChanceKind.COIN)) }
        on(88, "(roll|throw) [a|the] (dice|die)", "dice [roll|phenko]") { act(Act.Chance(ChanceKind.DICE)) }
        on(88, "(roll|throw) {n:num} (dice|die)") { act(Act.Chance(ChanceKind.DICE, times = it.num("n")!!.toInt().coerceIn(1, 20))) }
        on(87, "[give me|pick|choose|generate|tell me|get] [a|any] [random] number (between|from) {a:num} (and|to|-) {b:num}", "random number {a:num} (to|-) {b:num}") {
            val a = it.num("a")!!.toInt(); val b = it.num("b")!!.toInt()
            if (a == b) null else act(Act.Chance(ChanceKind.NUMBER, from = minOf(a, b), to = maxOf(a, b)))
        }
        on(86, "[give me|pick|generate|tell me|get] [a|any] random number") { act(Act.Chance(ChanceKind.NUMBER, from = 1, to = 100)) }
        on(80, "(pick|choose|decide|select) [one] [for me] (between|from|among|:) {x:text}", "(pick|choose|decide) {x:text}") { c ->
            val list = c.text("x")!!.split(Regex("""(?i)\s*,\s*(?:or|and)?\s*|\s+or\s+|\s+and\s+""")).map { it.trim() }.filter { it.isNotEmpty() }
            if (list.size in 2..12 && (c.text("x")!!.contains(',') || Regex("(?i) or | and ").containsMatchIn(c.text("x")!!))) act(Act.Chance(ChanceKind.PICK, list)) else null
        }
    }

    private fun MutableList<Rule>.self() {
        fun self(o: SelfOp) = act(Act.Self(o))
        on(95, "undo [that|it|this|last|the last one]", "(revert|reverse) [that|it|this]", "put it back", "(change|turn|switch|set) it back", "go back to how it was", "take that back", "(wapas|vapas) karo", "pehle jaisa karo", "ulta karo", "undo karo") { self(SelfOp.UNDO) }
        on(96, "(stop|pause|quit|halt) (listening|watching) [to me|now|me]", "(stop|pause) tara", "go to sleep tara", "take a (break|rest)", "[turn|switch] [the|your] (mic|microphone) off", "(turn|switch) off [the|your] (mic|microphone)", "sunna band karo", "(mat suno|dont listen)") { self(SelfOp.SLEEP) }
        on(96, "(start|keep|resume|begin) (listening|watching) [to me|always|all the time]", "listen [to me|up|all the time]", "wake up tara", "[turn|switch] [the|your] (mic|microphone) on", "(turn|switch) on [the|your] (mic|microphone)", "(sunna shuru karo|suno tara|suno)", "always listen [to me]", "hands free [mode]", "start hands free") { self(SelfOp.WAKE) }
        on(95, "(go on|carry on|keep going|proceed)", "(continue|finish) (what you were doing|what you started|the job|the task|your work|where you left off|the work)", "(pick up|resume|continue) where you left off", "continue [with] [the|that|your|my] (last|previous|interrupted) (task|job|request|thing)") { self(SelfOp.GO_ON) }
        on(95, "[start|open|begin] [a] (new|fresh) (chat|conversation|topic)", "(change|new) [the] (topic|subject)", "lets talk about something else", "forget (this|the|our) (chat|conversation)",
            "(end|stop|leave|exit|close|quit|finish) [the|this|my] (private|temporary|secret|incognito) [chat|conversation|mode]", "[go] back to [the] normal [chat|conversation|mode]", "(private|incognito|secret) [chat|conversation|mode] off", "turn off (private|incognito|secret) [chat|conversation|mode]") { self(SelfOp.FRESH) }
        on(95, "[start|open|begin] [a] (private|temporary|secret|incognito) (chat|conversation|mode)", "dont (keep|save|remember) (this|this chat|this conversation|what i say)", "incognito") { self(SelfOp.SECRET) }
        on(94, "again", "try [that|it] again", "repeat [that|it|this|the last one]", "(do|run) (it|that|this) again", "once more", "one more time", "same again", "(phir se|dobara|fir se) [karo]", "ek baar aur") { self(SelfOp.AGAIN) }
        on(94, "stop [it|that|now|tara|everything]", "cancel [it|that|this|everything]", "never mind", "nevermind", "(abort|halt|enough)", "(ruko|ruk jao|bas|rehne|chhodo|chodo)", "forget it", "leave it") { self(SelfOp.STOP) }
        on(95, "(update|upgrade) (yourself|tara)", "(check|look) for [a|an|any] [new|newer] (update|updates|version|versions) (of|for) (yourself|you|tara)", "is there [a|any] (new|newer) (version|update) (of|for) (you|yourself|tara)", "is there [a|an|any] (update|updates) for (you|yourself|tara)", "is there [a|any] (new|newer) version [out|available]", "do you have [a|an|any] [new|newer] (update|updates|version)", "are you up to date") { self(SelfOp.UPDATE) }
        on(95, "[i (want|would like) to] (send|give|leave|write) [some|my] feedback (about|on|for|to) (you|tara|your (maker|developer|creator))", "i have [some|an|a] (feedback|idea|suggestion|complaint) (about|for) (you|tara|your (maker|developer|creator))", "report a (bug|problem) (with|in) (you|tara)") { self(SelfOp.FEEDBACK) }
        on(95, "[i (want|would like) to] (give|leave) (tara|you|your (maker|repo|repository|project)) a star [on github]", "[i (want|would like) to] star (tara|you|your (repo|repository|project)) [on github]", "how (can|do) i (support|star) (tara|you|your maker|this project)", "[i (want|would like) to] support (tara|your maker|this project)", "open (your|taras) [page on] github [page|repo|repository]") { self(SelfOp.STAR) }
        on(94, "help [me]", "what can (you|i) (do|say|ask)", "[show|list] [me] [all|the|your] commands", "[show] examples", "(kya kya|kya) kar sakte ho", "how does this work", "how do i use (this|you)") { self(SelfOp.HELP) }
        on(86, "teach [you|tara] [to|how to|a skill|a routine|something] [new]", "(watch|learn from) me", "let me (show|teach) you [something|how]", "record a (skill|routine|task|macro)", "learn [a] [new] (skill|routine|task)") { act(Act.Teach()) }
        on(84, "teach (you|tara) [to|how to] {x:text}", "(learn how to|let me show you how to|watch me|i will teach you to|record a skill for|record a routine for) {x:text}", "(learn|watch|remember|see|look|notice|save) how i {x:text}", "(remember|save) how to {x:text}", "(let me|i will|i|now i) (teach|show) you [how] (i|to) {x:text}", "learn [this|a|my|the] [new] way (i|to) {x:text}") { act(Act.Teach(it.text("x")!!.replaceFirstChar(Char::uppercase))) }
    }

    /** What can follow "when". Built as automations with nothing to do yet. */
    val cues: List<Rule> = buildList {
        fun cue(t: Trigger): Out = act(Act.Automate(t, emptyList(), ""))
        val phones = "(headphones|earphones|earbuds|headset|buds|airpods|bluetooth headphones|wired headphones|bluetooth headset|bluetooth earphones|earphone|headphone)"
        on(80, "[i] (plug in|connect|attach|insert|plug) [in] [the|my|a] (charger|power|cable|phone|power cable|charging cable)", "[my|the|it] [phone] [is|starts|begins|on] (charging|plugged in|charge)", "charging (starts|begins|shuru)", "charger (connects|connected|lage|lagaun|lagau|lagta|lagao|laga)", "[i] (start|begin) charging", "i charge my phone", "i put [my|the] phone on charge", "[i] plug in", "[i] plug (it|my phone|the phone|this phone) in", "(its|it is) (charging|plugged in)") { cue(Trigger.Charging(true)) }
        on(80, "[i] (unplug|disconnect|remove|take off|pull out) [the|my] (charger|power|cable|phone|power cable)", "charging (stops|ends)", "[i] unplug [it]", "[i] stop charging", "charger (disconnects|disconnected|hataun|hatau|nikalu|nikle|removed)", "[my] phone (stops charging|is unplugged)") { cue(Trigger.Charging(false)) }
        on(81, "[my|the|phone] battery [level|percentage] [is|goes|drops|falls|gets|reaches|hits|dips] [down] (below|under|less than|lower than|to|at|se kam) {n:num} [percent]", "[my|the] battery {n:num} [percent] (se kam|or less|or lower) [ho|hai]") { cue(Trigger.Battery(it.num("n")!!.toInt().coerceIn(1, 99))) }
        on(80, "[my|the|phone] battery [is|gets|goes|runs] (low|kam) [ho]", "[i|phone] (is|am) low on battery") { cue(Trigger.Battery(20)) }
        on(80, "[my|the|phone] [battery] [is|gets|reaches] (full|fully charged|charged|100 percent)", "[my|the] battery (reaches|hits|is above|goes above|is over) {n:num} [percent]") { cue(Trigger.Battery(it.num("n")?.toInt()?.coerceIn(1, 100) ?: 100, below = false)) }
        on(80, "[i] (plug in|connect|put on|wear|attach|insert|put in|use) [my|the|a] $phones", "[my|the] $phones [are|is|get] (connect|connects|connected|plugged in|lage|lagau|lagaun|on)") { cue(Trigger.Headphones(true)) }
        on(80, "[i] (unplug|disconnect|remove|take off|take out|pull out) [my|the|a] $phones", "[my|the] $phones [are|is|get] (disconnect|disconnects|disconnected|unplugged|removed|off|hataun|hatau)") { cue(Trigger.Headphones(false)) }
        on(79, "[i|we] (open|launch|start|use|enter|play|am using|am in) [the|up] {a:app} [app]", "{a:app} [app] [is] (opens|starts|opened|launches|khule|kholu|kholun|open|on screen)", "[main] {a:app} (kholu|kholun|open karu|open karun)") { cue(Trigger.AppOpened(it.app().label, it.app().id)) }
        on(78, "[i|we] (get|receive|have) [a|an|any|new] [new] (message|notification|text|email|mail|alert|sms) (from|on|in|by) {x:text}", "{x:text} (messages|texts|mails|emails|notifies|pings|writes) [to] [me]", "[a|an] (message|notification|email|mail|alert) (comes|arrives|aaye|aata) (from|in from) {x:text}") { cue(Trigger.Notified(it.text("x")!!)) }
        on(80, "[i] unlock [my|the] [phone] [in the morning|for the first time|for the first time today|first thing]", "[i] wake up", "my day (starts|begins)", "first unlock [of the day]") { cue(Trigger.FirstUnlock) }
        on(80, "[i|phone|it] (connect|connects|connected|join|joins|get on|gets on|is on|am on) [to] [the|my|a] wifi", "[the|my] wifi [is] (connects|connected|on|available|connect)") { cue(Trigger.Wifi(true)) }
        on(76, "(you|i|we) see [the|a|an] {x:text} [on [the|my] screen]", "[a|an|the] {x:text} (appears|shows up|pops up|comes up|comes on|is visible|is on screen|is on the screen|shows on screen)", "(it|the screen|the page|the app) (says|shows) {x:text}") { c -> c.text("x")!!.trim('"', '“', '”', '\'', ' ').takeIf { it.length in 2..60 }?.let { cue(Trigger.Seen(it.removeSuffix(" button"))) } }
        on(80, "[i] (leave|disconnect|disconnects|lose|loses) [from] [the|my] wifi", "[the|my] wifi [is] (disconnects|disconnected|off|drops|lost|goes off)") { cue(Trigger.Wifi(false)) }
    }
}
