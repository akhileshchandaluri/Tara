package dev.tara.engine

/**
 * Messages that want to trick somebody out of money or a code. Judged on the phone alone, and never by a single word: a trick needs a story
 * (your account is blocked, you have won, you are wanted by the police) and something it wants (a code, a payment, a tap on a strange link).
 * A bank that says "never share your OTP" has neither.
 */
object Bait {
    /** What was found out about a message. [why] is said to the owner, so every reason has to be true of this very message. */
    class Verdict(val kind: String, val why: List<String>, val advice: String, val score: Int)

    private class Sign(val story: Boolean, val weight: Int, val why: String, words: String, val kind: String? = null, val advice: String? = null) { val find = Regex("(?i)$words") }

    private const val PIN = "No bank, shop or government office ever asks for a code or a PIN. Whoever has it has your money."
    private val signs = listOf(
        // Stories
        Sign(true, 2, "it says an account or a card will be blocked", "\\b(?:kyc|pan ?card|pan|aadhaar|aadhar|a/?c|account|wallet|net ?banking|yono|sim(?: card)?|debit card|credit card|atm card|fastag|upi)\\b[^.!?\\n]{0,60}\\b(?:block(?:ed)?|suspend(?:ed)?|deactivat\\w+|expir\\w+|clos(?:ed|ure)|on hold|froze\\w*|restricted|not (?:been )?updated|pending|incomplete)\\b|\\bkyc (?:update|verification)\\b|\\b(?:update|complete|verify|link)\\b[^.!?\\n]{0,25}\\b(?:kyc|pan ?card|pan|aadhaar|aadhar)\\b", "A message about a blocked account", "Your bank never sends such a link. If you’re unsure, open the bank’s own app or call the number on your card."),
        Sign(true, 2, "it threatens to cut the electricity", "\\b(?:electric(?:ity)?|power|bijli|light)\\b[^.!?\\n]{0,60}\\b(?:disconnect\\w*|cut|stopped|off)\\b", "The electricity trick", "Look up what you owe in the official app of your electricity company. No officer sends a mobile number for it."),
        Sign(true, 2, "it says a parcel is stuck", "\\b(?:parcel|package|courier|consignment|shipment|delivery)\\b[^.!?\\n]{0,70}\\b(?:held|stuck|hold|customs|undeliver\\w*|fail(?:ed|s|ure)?|could ?n(?:o|')t be delivered|unable to deliver|incomplete|wrong address|returned)\\b", "The parcel trick", "Look at your orders in the shop’s own app. Couriers don’t take a fee through a link."),
        Sign(true, 3, "it threatens with the police", "\\b(?:digital arrest|arrest warrant|narcotics|money laundering|non[- ]bailable|cyber ?(?:crime|cell|police) (?:officer|department|branch)|(?:cbi|ncb|trai|customs|police|court)\\b[^.!?\\n]{0,40}\\b(?:case|notice|complaint|fir|warrant|illegal|summon))", "The false police", "There is no such thing as an arrest over a call or a chat. Hang up and call 1930, the cyber crime helpline."),
        Sign(true, 2, "it promises easy money", "\\b(?:earn|income|salary|payment|get paid)\\b[^.!?\\n]{0,30}(?:₹|rs\\.?|inr)? ?\\d[\\d,]*[^.!?\\n]{0,20}\\b(?:daily|per day|a day|every day|/day|per hour|weekly)\\b|\\b(?:daily|per day) (?:income|payment|earning|salary)\\b|\\blik(?:e|ing) (?:youtube|instagram) videos\\b|\\bguaranteed (?:returns?|profits?)\\b|\\bdouble your money\\b", "A job that isn’t one", "Real work never asks you to pay or to move to Telegram first."),
        Sign(true, 2, "it offers a job nobody asked for", "\\b(?:part[- ]?time (?:job|work)|work from home|online (?:job|work)|home based job)\\b"),
        Sign(true, 2, "it threatens with a traffic fine", "\\b(?:e-?challan|challan|traffic (?:fine|violation|penalty)|rto)\\b", "The false traffic fine", "Look it up yourself on echallan.parivahan.gov.in. Fines never come as a file or an app."),
        Sign(true, 2, "it says you have won something", "\\b(?:congratulations?|congrats|you(?: ha|')ve won|you won|lucky (?:draw|winner|customer)|lottery|jackpot|kbc|selected (?:as|for) (?:a |the )?(?:winner|prize|reward))\\b|\\breward points?\\b[^.!?\\n]{0,40}\\b(?:expir\\w+|redeem|worth)\\b", "A prize nobody gives", "Whoever has won something never has to pay or log in for it."),
        Sign(true, 2, "it wants money for a refund or a loan", "\\b(?:refund|tax refund|cashback)\\b[^.!?\\n]{0,50}\\b(?:approved|pending|eligible|claim|credited|process)\\b|\\b(?:instant|pre-?approved|personal) loan\\b[^.!?\\n]{0,60}\\b(?:approved|without|no (?:documents?|cibil)|minutes|click|apply)\\b", "A refund or a loan out of nowhere", "Check it in the official app. A refund never needs your PIN."),
        Sign(true, 2, "somebody says they have a new number and needs money", "\\b(?:(?:this is )?my (?:new|temporary|other) (?:number|no)\\b|(?:phone|mobile)(?: is| got| was)? (?:broken|broke|lost|stolen|damaged)|lost my (?:phone|mobile))", "Somebody with a new number", "Call the person on the number you already have before you send anything."),
        // What it wants
        Sign(false, 3, "it asks for a code or a PIN", "\\b(?:send|share|tell|give|provide|enter|forward|submit|confirm)\\b(?: me| us| with us)?(?: the| your| that| this)?[^.!?\\n]{0,25}\\b(?:otp|cvv|(?:upi |atm )?pin(?! ?code)|m-?pin|password|passcode|one[- ]time (?:password|code)|card (?:number|details)|(?:6|six|4|four)[- ]digit (?:code|number))\\b", null, PIN),
        Sign(false, 4, "it wants your PIN so that you get money", "\\b(?:scan|enter|approve|accept|put)\\b[^.!?\\n]{0,40}\\b(?:qr(?: code)?|pin|request|collect)\\b[^.!?\\n]{0,40}\\b(?:receive|get|claim|collect|credited?|refund|money)\\b|\\b(?:to|and) (?:receive|get|claim)\\b[^.!?\\n]{0,40}\\b(?:scan|enter)\\b[^.!?\\n]{0,25}\\b(?:qr|pin)\\b", "The PIN that costs money", "A PIN is only ever needed to pay, never to receive."),
        Sign(false, 3, "it wants you to install something", "\\.apk\\b|\\b(?:any ?desk|team ?viewer|quick ?support|rust ?desk|screen ?share)\\b|\\b(?:install|download)\\b[^.!?\\n]{0,25}\\b(?:this|the|below|attached) (?:app|application|file)\\b", null, "Don’t install it. An app from a message can read your codes and see your screen."),
        Sign(false, 2, "it wants money", "\\b(?:pay|send|transfer|deposit|need)\\b(?: me| us)?[^.!?\\n]{0,35}(?:(?:₹|rs\\.?|inr) ?\\d|\\d[\\d,]{2,} ?(?:rs|rupees|inr|/-)|\\b(?:fee|charges?|token|registration (?:amount|fee)|money|amount|penalty|fine)\\b)", null, null),
        Sign(false, 1, "it wants you to call a private number", "\\b(?:call|contact|whatsapp|msg|message|dial|reach)\\b[^.!?\\n]{0,45}(?:\\+?91[- ]?)?\\b[6-9]\\d{4}[- ]?\\d{5}\\b", null, null),
        Sign(false, 1, "it leads to Telegram or WhatsApp", "\\b(?:t\\.me|wa\\.me|telegram)\\b", null, null),
        // How it says it
        Sign(false, 1, "it hurries you", "\\b(?:immediately|urgent(?:ly)?|right now|within (?:\\d+|24|few) ?(?:hours?|hrs?|minutes?|mins?)|today (?:only|itself|night)|tonight|last (?:warning|chance|day|reminder)|final (?:notice|warning)|act now|as soon as possible|asap|before \\d+ ?(?:pm|am)|dear (?:customer|consumer|user|sir))\\b", null, null)
    )
    private val url = Regex("(?i)\\b(?:https?://)?((?:[a-z0-9-]+\\.)+[a-z]{2,12})(?:/[^\\s]*)?"); private val raw = Regex("(?i)https?://\\d{1,3}(?:\\.\\d{1,3}){3}")
    private val short = setOf("bit.ly", "tinyurl.com", "t.ly", "cutt.ly", "rb.gy", "is.gd", "tiny.cc", "shorturl.at", "goo.gl", "ow.ly", "rebrand.ly", "surl.li", "s.id", "v.gd", "t.co", "bitly.ws")
    private val cheap = setOf("xyz", "top", "club", "online", "site", "live", "click", "link", "buzz", "icu", "vip", "shop", "cc", "tk", "ml", "ga", "cf", "gq", "pw", "work", "support", "help", "win", "bid", "loan", "rest", "cfd", "sbs", "lol", "info")
    private val brands = listOf("sbi", "hdfc", "icici", "axis", "kotak", "pnb", "canara", "bob", "paytm", "phonepe", "gpay", "amazon", "flipkart", "indiapost", "fedex", "dhl", "bluedart", "netflix", "whatsapp", "uidai", "incometax", "irctc", "bescom", "airtel", "jio", "yono")
    /** The part of an address that somebody has registered: "in" and "co.in" belong to everybody. */
    private fun own(host: String) = host.lowercase().split('.').let { p -> if (p.size >= 3 && p[p.size - 2] in setOf("co", "gov", "ac", "org", "net", "nic", "bank") && p.last().length == 2) p.takeLast(3) else p.takeLast(2) }.joinToString(".")
    private fun strange(text: String): String? {
        if (raw.containsMatchIn(text)) return "its link has no name, only numbers"
        for (m in url.findAll(text)) { val host = m.groupValues[1].lowercase(); val o = own(host); val name = o.substringBefore('.')
            if (host in short || o in short) return "its link hides where it leads"
            // "sbi-kyc-update.xyz" is not the bank, and "sbi.co.in" is.
            if (brands.any { b -> Regex("(?:^|[-.])$b(?:[-.]|$)|^$b\\d|$b-").containsMatchIn(host) && name != b && !name.startsWith(b + "bank") && name !in setOf("onlinesbi", "axisbank", "pnbindia", "canarabank", "sbicard", "hdfcbank", "icicibank", "kotak") }) return "its link only pretends to be the real one"
            if (o.substringAfterLast('.') in cheap) return "its link leads to an address nobody knows" }
        return null
    }
    /** Those who really write to their customers, by the name of their page. */
    private val real = brands.toSet() + "onlinesbi axisbank pnbindia canarabank sbicard hdfcbank icicibank kotakbank bankofbaroda bankofindia unionbankofindia indianbank idfcfirstbank yesbank federalbank indusind rblbank aubank google gmail youtube microsoft live outlook apple icloud facebook instagram linkedin twitter x telegram spotify hotstar primevideo zoom github dropbox adobe swiggy zomato blinkit zepto uber ola rapido myntra meesho ajio nykaa makemytrip goibibo redbus bookmyshow airtelthanks bsnl vi myvi licindia npci paypal razorpay cred groww zerodha upstox delhivery ecomexpress xpressbees shadowfax tatapower adanielectricity".split(' ')
    /** "Your account will be blocked", and then an address that is nobody's one knows. The real bank sends its customers to its own page. */
    private fun foreign(text: String): String? = url.findAll(text).map { it.groupValues[1].lowercase() }.firstOrNull { h -> val o = own(h); o.substringBefore('.') !in real && !Regex("(?:^|\\.)(?:gov|nic|bank)\\.in$|\\.(?:bank|sbi|gov)$").containsMatchIn(h) }?.let { "its link isn’t the page of any bank" }
    /** "Share this OTP with the delivery partner" is how a parcel really is handed over. "Never share it" is a warning. */
    private val handover = Regex("(?i)\\b(?:deliver\\w*|driver|captain|rider|valet|ride|trip|pick ?up|cab|auto|parcel|package)\\b"); private val never = Regex("(?i)\\b(?:never|do ?n(?:o|'|’)?t|not to|please do not|avoid|beware|will never|does not)\\b[^.!?\\n]{0,60}\\b(?:share|disclose|tell|give|ask|reveal|send|provide|call|click)\\w*\\b[^.!?\\n]*")
    /** Two people who know each other hurry each other all day. */
    private const val ENOUGH = 4

    /** What is wrong with [text], or null when it looks fine. [known] is a sender from the owner's own contacts. */
    fun look(text: String, known: Boolean = false): Verdict? {
        if (text.length < 24) return null; val t = text.replace('\u00a0', ' ').replace(Regex("[ \\t]+"), " ").take(4000); val said = t.replace(never, " "); val hits = signs.filter { s -> s.find.find(said)?.let { m -> !(s.weight == 3 && !s.story && PIN == s.advice && handover.containsMatchIn(said.substring(maxOf(0, m.range.first - 60), minOf(said.length, m.range.last + 60)))) } == true }.toMutableList()
        val story = hits.filter { it.story }; val link = strange(t) ?: if (story.any { "blocked" in it.why }) foreign(t) else null; val wants = hits.filter { !it.story && it.weight > 1 }; val score = hits.sumOf { it.weight } + if (link != null) 2 else 0
        // Without a story and something that is wanted there is no trick, however loud the message is.
        val pulls = wants.isNotEmpty() || link != null || hits.any { !it.story && "number" in it.why || "Telegram" in it.why }; val hard = hits.any { it.weight >= 4 }
        if (score < ENOUGH + (if (known) 2 else 0) || !(story.isNotEmpty() && pulls || hard || wants.sumOf { it.weight } + (if (link != null) 2 else 0) >= 5)) return null
        val main = hits.maxByOrNull { (if (it.kind != null) 10 else 0) + it.weight }; val advice = hits.filter { it.advice != null }.maxByOrNull { it.weight }?.advice
        return Verdict(main?.kind ?: "A message that wants too much", (hits.sortedByDescending { it.weight }.map { it.why } + listOfNotNull(link)).distinct().take(4), advice ?: "Don’t open the link, and don’t pay or tell them anything.", score)
    }

    private val ask = Regex("^(?:(?:tara|hey|ok|please) )*(?:is|are|could|can|does|do|check|tell me)(?: if| whether)? ?(?:this|that|it|these|they|i|the)?(?: (?:message|sms|text|mail|email|link|offer|number|sender|person|one|call|job|really|look|looks|like|be|is|are|a|an|here))*(?: (?:real|fake|a scam|scam|scammer|fraud|a fraud|genuine|legit|legitimate|safe|spam|phishing|a trick|trustworthy|true|trust (?:this|it|them|that)(?: message| link| person| sender| number)?))(?: or (?:not|fake|real|a scam|scam|genuine|legit|spam))?$")
    /** "Is this a scam?", about what is on the screen. */
    fun asked(text: String): Boolean = Names.plain(text).let { p -> ask.matches(p) && Regex("\\b(?:real|fake|scam|scammer|fraud|genuine|legit|legitimate|safe|spam|phishing|trick|trustworthy|trust)\\b").containsMatchIn(p) && !Regex("\\b(?:fake news|safe mode|real madrid)\\b").containsMatchIn(p) }
}
