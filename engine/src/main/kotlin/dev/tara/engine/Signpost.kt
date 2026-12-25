package dev.tara.engine

/**
 * People say "make the text bigger", and the phone calls it "Font size". This is what the makers of phones call the things people ask for:
 * first the setting itself, then, after the bar, the pages it lies on. It is only asked when her own sense isn't sure.
 */
object Signpost {
    private class Way(val asked: Regex, val there: List<String>, val pages: List<String>)
    private fun plain(s: String) = Names.plain(s.replace('‑', '-').replace("Wi-Fi", "wifi", true)).split(' ').filter { it != "and" }.joinToString(" ")

    private val WAYS: List<Way> by lazy { """
        \b(?:text|fonts?|letters?|words|writing)\b.*\b(?:big|larg|small|tin|size|huge|increase|read)|\b(?:big|larg|small)\w* (?:text|fonts?|letters?|words|writing) = font size; font size and style; text size; display size and text; font and display size; font size and weight; font | display; accessibility
        \bdark (?:mode|theme)|\bnight mode|\bblack (?:mode|theme|background)|\blight (?:mode|theme) = dark; dark theme; dark mode; dark mode settings; colour scheme | display
        \beasy mode|\b(?:everything|icons?|phone) (?:is |are |look )?(?:bigger|larger|simpler|easier)|\bsimpl(?:e|er|ify)\b|\bfor (?:my |an? )?(?:grand\w*|mother|father|mom|dad|parents?|elder\w*|old) = easy mode; simple mode; simple view; screen zoom; display size and text; font size and style | display; accessibility; additional settings; special features
        \bblue light|\beye (?:comfort|care|protection)|\bnight light|\byellow = night light; eye comfort shield; eye comfort; reading mode; eye care; eye protection | display
        \b(?:screen|display|phone)\b.*\b(?:on longer|stays?|awake|time ?out|sleep|switch(?:es)? off|turn(?:s|ing)? off|go(?:es|ing)? off|(?:go|goes|going|turns?|turning) (?:dark|black))\b|\bkeep\b.*\bscreen on = screen timeout; screen time-out; auto screen off; automatic screen off; auto-lock; auto lock; screen off; sleep | display; lock screen
        \bbright|\bdim(?:mer)?\b = brightness level; brightness; adaptive brightness; auto brightness | display
        \banimations?\b|\bmotion effects? = remove animations; reduce animations; reduce motion; disable animations; remove animation | colour and motion; color and motion; accessibility; vision enhancements; visibility enhancements; vision; additional settings
        \brotat|\bsideways|\blandscape = auto-rotate screen; auto-rotate; auto rotate; rotate | display; accessibility
        \brefresh rate|\bsmooth|\b(?:60|90|120|144) ?hz = smooth display; motion smoothness; screen refresh rate; refresh rate | display; accessibility
        \balways on display|\bclock.*(?:locked|lock screen) = always on display; always show time and info; ambient display; lock screen | display; lock screen and aod; lock screen; always-on display and lock screen
        \b(?:notif\w*|message|alert)s? (?:sound|tone|ringtone)|\bsound of (?:the |my )?(?:notif|message) = default notification sound; notification sound; notification ringtone; notification volume | sound and vibration; sounds and vibration; sound; sounds
        \bring ?tones?\b|\b(?:call|ringing) sound|\bsound (?:of|for|when) .*call = phone ringtone; ringtone; ringtones; ringtone and vibration | sound and vibration; sounds and vibration; sound; sounds
        \bvibrat|\bhaptic|\bbuzz = vibration and haptics; vibration intensity; vibration; haptics; call vibration; vibrate on ring; vibrate for calls | sound and vibration; sounds and vibration; sound; accessibility
        \bdo not disturb|\bdnd\b = do not disturb; modes | modes; sound and vibration; sounds and vibration; notifications
        \bvolume|\blouder|\bquieter|\bring louder = ring volume; ring and notification volume; volume; media volume; volumes | sound and vibration; sounds and vibration; sound; sounds
        \bwall ?paper|\bbackground (?:picture|photo|image)|\bpicture (?:on|behind) (?:my |the )?(?:home|lock) = wallpaper and style; wallpapers; wallpaper; wallpapers and style; wallpapers and themes; wallpaper and themes; wallpapers and personalisation; wallpapers and personalization; personalisations; personalizations; more wallpapers; change wallpapers | display; themes
        \bhot ?spot|\btether|\bshare (?:my |the )?(?:internet|data|network) = hotspot and tethering; mobile hotspot and tethering; wifi hotspot; mobile hotspot; portable hotspot; personal hotspot; use hotspot | network and internet; connections; connection and sharing; sim and network; mobile network; network
        \b(?:flight|air ?plane|aeroplane|plane|flying)\b = airplane mode; aeroplane mode; flight mode | network and internet; connections; network; connection and sharing
        \bdata\b.*\b(?:used?|usage|limit|left|saver|warning)|\bhow much (?:mobile |cellular )?data|\bmobile data|\bsave data = data usage; app data usage; data saver; mobile data; mobile data and data usage; sims; sim manager; sim cards and mobile networks | network and internet; connections; sim and network; mobile network; network
        \be?sims?\b|\broaming = sims; sim manager; sim cards and mobile networks; sim card and mobile data; mobile networks; roaming; data roaming | network and internet; connections; mobile network; network; sim and network
        \bvpn\b = vpn; vpn and private dns; private dns | more connection settings; network and internet; connections; connection and sharing; more connectivity options
        \b(?:head ?phones?|ear ?buds?|ear ?phones?|air ?pods|buds|speaker|bluetooth|smart ?watch|car)\b = pair new device; bluetooth; use bluetooth; connected devices | connected devices; connections; bluetooth and device connection; device connection
        \bquick share|\bnearby|\bshare files = quick share; nearby share; samsung share | connected devices; connection preferences; connection and sharing; google
        \b(?:cast|mirror)|\b(?:on|to|onto) (?:my |the |a )?(?:tv|television|big screen)\b = cast; smart view; screen cast; screencast; wireless display; screen mirroring; multi-screen interaction | connection preferences; connected devices; connections; connection and sharing; device connection; more connectivity options
        \bwi-?fi|\binternet|\bnetwork = internet; wifi; wlan; wifi and internet | network and internet; connections; network
        \b(?:free|clear|make|more|check)\b.*\b(?:space|storage|room)|\bstorage|\bphone is full|\bmemory (?:is )?full = storage; free up space; internal storage; storage space | device care; battery and device care; about device; about phone; additional settings
        \bbattery percent = battery percentage; show battery percentage; status bar | battery; status bar; notifications; notification and status bar; display
        \bsave (?:the |my |some )?battery|\bbattery.*\b(?:last|longer|saver|saving)|\bpower sav = battery saver; power saving; power saving mode; power saver; use battery saver | battery; battery and device care; device care; battery and performance
        \bbattery|\bpower usage = battery usage; view details; usage; battery health | battery; battery and device care; device care; battery and performance
        \bback ?up|\brestore my|\bcloud\b = backup; back up data; backup and restore; google backup; backup by google one; backup and reset; accounts and backup; back up and migrate | system; accounts and backup; google; additional settings; system and updates; about phone; about device
        \bkey ?board|\bauto ?correct|\bswipe typing|\btyping = on-screen keyboard; keyboard; keyboard list and default; virtual keyboard; keyboard and input method; languages and input; language and keyboard; keyboards | system; general management; additional settings; system and updates; system settings
        \blanguages?\b|\b(?:phone|everything) (?:in|to|into) (?:english|hindi|kannada|telugu|tamil|marathi|bengali|malayalam|gujarati|punjabi) = system languages; languages; languages and input; language; language and region; languages and region; app languages | system; general management; additional settings; system and updates; system settings
        \bdate\b.*\btime|\b(?:correct|right|exact) (?:time|date)|\btime ?zone|\b24.?hour|\b(?:clock|time|date) (?:is )?wrong|\bchange (?:the |my )?(?:date|time|clock)\b = date and time; set time automatically; automatic date and time | system; general management; additional settings; system and updates; system settings
        \b(?:updates?|upgrade)\b.*\b(?:phone|android|software|system)|\b(?:software|system|android) (?:updates?|upgrade)|\b(?:latest|new|newer|newest) (?:version|android)\b = software updates; system update; software update; system updates; download and install; check for update | system; about phone; about device; system and updates
        \bfinger ?prints?|\bface (?:unlock|id|recognition|lock)|\bbiometric|\bwith (?:my |a )?(?:face|finger|thumb)\b = fingerprint and face unlock; face and fingerprint unlock; fingerprint unlock; fingerprints; fingerprint; face unlock; face recognition; biometrics; device unlock; screen lock and biometrics; fingerprint face and password; fingerprint face and screen lock | security and privacy; security; password and security; passwords and security; biometrics and password; lock screen
        \b(?:notif\w*|messages?|chats?)\b.*\b(?:lock ?screen|locked)|\block ?screen.*\bnotif|\bhide (?:my )?(?:notif|messages?) = notifications on lock screen; lock screen notifications; sensitive notifications; hide sensitive content | notifications; lock screen; notifications and status bar; notification and status bar
        \block an? app|\block (?:my )?(?:apps|whatsapp|photos|gallery)|\bhide (?:an? |my )?apps? = app lock; private space; secure folder; app protection; hide apps; app encryption | security and privacy; privacy; security; password and security; apps; privacy protection
        \b(?:password|passcode|pin|pattern|lock) (?:on|for|to) (?:my |the )?(?:phone|screen)|\b(?:screen|phone) lock|\block (?:my |the )?(?:phone|screen)|\bpin\b|\bpattern\b|\block screen (?:password|pin|pattern)|\bpasscode = screen lock; screen lock type; set screen lock; device unlock; screen lock and biometrics; lock screen password; fingerprint face and screen lock | security and privacy; lock screen; lock screen and aod; security; password and security; passwords and security; biometrics and password
        \bnotif\w* history|\b(?:old|missed|deleted|past) notif = notification history | advanced settings; notifications; notifications and status bar
        \bnotif = app notifications; manage notifications; app settings; notifications from apps | notifications; notifications and status bar; notification and status bar; apps
        \bdefault (?:browser|apps?|phone|dialler|dialer|sms|messag|launcher|home|keyboard|music)|\bdefault\b|\b(?:which|what|the|another) (?:app|browser)\b.*\bopens?\b = default apps; choose default apps; default app settings; default app | apps; app management; app manage
        \bpermission|\b(?:use|uses|using|access)\b.*\b(?:camera|mic|microphone)|\bspying = permission manager; app permissions; permissions; privacy dashboard; privacy controls | security and privacy; privacy; apps; app management; privacy protection
        \buninstall|\b(?:delete|remove|get rid of) (?:an? |the |some |old )?apps?\b|\bcache|\bapp data|\bforce stop = see all apps; all apps; app management; manage apps; app info; your apps; installed apps; app list | apps; app management; storage
        \blocation|\bgps = use location; location; location services; app location permissions | security and privacy; privacy; connections
        \b(?:find|locate|track)\b.*\b(?:lost|stolen|my) (?:phone|device|mobile)\b(?! number)|\bphone (?:is |gets |was )?(?:lost|stolen) = find hub; find my device; find my mobile; device finders; theft protection | security and privacy; security; google; find device
        \b(?:my|phone|own|sim) (?:phone |mobile )?number\b|\bimei|\bserial number = phone number; my phone number; sim status; status information; imei | about phone; about device; my device; system
        \b(?:android|software|which|what) version|\bversion of android = android version; software information; version; os version | about phone; about device; my device; system
        \b(?:model|name) of (?:my |the |this )?phone|\bwhich phone|\bphone name|\brename = device name; phone name; model; model name; device details | about phone; about device; my device
        \bemergency|\bsos\b|\bmedical|\baccident = emergency contacts; emergency sos; emergency information; medical info; medical information; car crash detection | safety and emergency; emergency; password and security; security and privacy; special features
        \bscreen ?time|\bkids?\b|\bchild|\bparental|\b(?:son|daughter)\b|\bapp timers?|\blimit\b|\btoo much time = parental controls; app timers; screen time; dashboard; app limits | digital wellbeing and parental controls; digital wellbeing; screen time
        \bzoom|\bmagnif|\bsee (?:it |things |everything )?better = magnification; magnifier; display size and text; screen zoom | accessibility; vision enhancements; vision; additional settings
        \bread\w*\b.*\b(?:aloud|out|to me)|\btalk ?back|\bscreen reader|\bspeaks?\b|\bblind = talkback; select to speak; text-to-speech output; text to speech | accessibility; vision; additional settings
        \bcaptions?|\bsubtitles?|\bhard of hearing|\bdeaf = live caption; caption preferences; live transcribe; captions; caption | sound and vibration; accessibility; hearing enhancements; hearing
        \bgr[ae]y ?scale|\bblack and white|\bcolou?r (?:correction|blind)|\binvert = colour correction; color correction; colour inversion; color inversion; colour adjustment; color adjustment | colour and motion; color and motion; accessibility; vision enhancements; vision
        \b(?:google )?accounts?\b|\bsign in to google|\bgmail = add account; accounts; passwords passkeys and accounts; passwords and accounts; manage accounts; accounts and sync; users and accounts; accounts and backup | google
        \bnavigation (?:bar|buttons?|mode)|\bgestures?|\b(?:back|three|3) buttons? = navigation mode; navigation bar; system navigation; gesture navigation; navigation gestures; system navigation bar; gestures | display; system; home screen; additional settings; system and updates; special features
        \bone.?hand = one-handed mode | gestures; system; advanced features; additional settings; special features
        \b(?:home screen|app) (?:layout|grid|icons?)|\bicons? (?:size|bigger|smaller|shape) = app grid; home screen grid; icon size; icons; themed icons; home screen | wallpaper and style; home screen; home screen and lock screen; themes
        \bdeveloper = developer options; build number | system; about phone; software information; additional settings
    """.trim().lines().map { it.trim() }.filter { " = " in it && " | " in it }.map { l ->
        val (asked, names) = l.split(" = ", limit = 2); val (there, pages) = names.split(" | ", limit = 2)
        Way(Regex(asked), there.split(';').map(::plain), pages.split(';').map(::plain))
    } }

    private val DEVICE = Regex("\\b(?:phone|mobile|screen|display|notif\\w*|key ?board|ring\\w*|battery|android|apps?|lock\\w*|sims?|bluetooth|wi-?fi|data|volume|sounds?|text|fonts?|letters?|settings?|hot ?spot|internet|storage|location|wall ?paper)\\b")
    private val CHANGE = Regex("^(?:change|set|turn|switch|make|enable|disable|connect|pair|add|remove|increase|decrease|lower|raise|stop|hide|lock|update|free|clear|check|save)\\b")
    /** Whether this is about something in a phone's settings. A question has to name a part of the phone: "how do I learn a language" is about something else. */
    fun knows(goal: String, asked: Boolean): Boolean { val g = goal.lowercase(); return !g.startsWith("get to ") && !g.startsWith("reach ") && WAYS.any { it.asked.containsMatchIn(g) } && (DEVICE.containsMatchIn(g) || !asked && CHANGE.containsMatchIn(g)) }

    /** What to look for on a page she can't see herself: "Screen lock" for a password on the phone. */
    fun hint(goal: String): String? { val g = goal.lowercase(); return WAYS.firstOrNull { it.asked.containsMatchIn(g) }?.there?.first()?.replaceFirstChar(Char::uppercaseChar) }

    private val HOMES = """
        contacts?\b|phone ?book|address book = contacts
        block\w* .*\b(?:number|caller|calls?|person)|call (?:log|history|record\w*|forward\w*|waiting)|missed calls?|speed dial|voice ?mail = dialer; .phone; incallui
        alarms?\b|timers?\b|stop ?watch|world clock = clock
        calendar|(?:add|create|make|delete|move|change) (?:an? |the |my )?(?:event|appointment)|birthdays? = calendar
        albums?\b|gallery|(?:edit|crop|delete|hide|find|recover|rotate|sort) (?:an? |the |my |some |old |deleted )*(?:photos?|pictures?|pics?|videos?) = photos; gallery
        (?:take|record|shoot) (?:an? |the )?(?:photo|picture|selfie|video|panorama)|portrait mode|camera = camera
        (?:sms|text messages?)\b = messaging; .mms
        downloads?\b|downloaded|files?\b|zip\b = documentsui; myfiles; .files; filemanager; fileexplorer
        notes?\b = notes; .keep
        offline maps?|save (?:a |my )?(?:place|location) = apps.maps
    """.trim().lines().map { l -> val (asked, ids) = l.trim().split(" = "); Regex("\\b(?:$asked)") to ids.split("; ") }
    /** Where somebody learns this when they named no app: contacts live in the contacts, whoever made them. */
    fun home(goal: String, apps: List<AppName>): AppName? { val g = goal.lowercase(); return HOMES.firstOrNull { it.first.containsMatchIn(g) }?.second?.firstNotNullOfOrNull { k -> apps.firstOrNull { a -> k in ("." + a.id.lowercase()) } } }

    /** Whether [app] is where a phone keeps its settings. Some makers have put parts of them into apps of their own. */
    fun settings(app: String) = app.contains("settings") || app in setOf("com.samsung.android.lool", "com.samsung.accessibility", "com.google.android.apps.wellbeing", "com.samsung.android.forest", "com.miui.securitycenter", "com.android.wallpaper", "com.google.android.apps.wallpaper", "com.samsung.android.app.dressroom")

    /**
     * What to press for [goal] on a page of the settings. The setting itself comes before the page it lies on, and what a line is called
     * comes before what stands in small letters below it, although "Dark theme, font size" there says just as well where the way goes.
     * [done] holds what has been pressed already.
     */
    fun pick(goal: String, s: Scene, done: (String) -> Boolean = { false }): Finger.Pick? {
        val g = goal.lowercase(); val rows = Finger.seen(s).filter { (n, l) -> !done(l) && !n.editable && n.box.y > s.height / 30 }
        // Whoever says exactly what stands there means exactly that, whatever else would fit as well.
        rows.firstOrNull { (n, l) -> val head = l.substringBefore(", "); Here.word(goal, head) >= 1f && Here.word(head, goal) >= 1f && (s.touchable(n).clickable || n.checkable) }?.let { (n, l) -> return Finger.Pick(n, .97f, true, l) }
        val w = WAYS.firstOrNull { it.asked.containsMatchIn(g) } ?: return null
        var best: Finger.Pick? = null; var least = Int.MAX_VALUE
        for ((n, label) in rows) {
            val l = " " + plain(label) + " "; if (l.length > 200) continue
            for ((i, name) in (w.there + w.pages).withIndex()) {
                val at = l.indexOf(" $name "); if (at < 0) continue
                // "Learn more about language preferences" is a sentence and leads nowhere. Below the name of a line, after the comma, the same word is a hint.
                if (at > 0 && !label.contains(',') && !label.contains('\n') && l.trim().split(' ').size > name.split(' ').size + 2) continue
                // What begins with the name is called that. A word that is the whole line fits better than one of many.
                val rank = i * 4 + (if (at == 0) 0 else 2) + if (l.length <= name.length + 2 || at > 0) 0 else 1
                if (rank < least && (at == 0 || i < w.there.size)) { least = rank; best = Finger.Pick(n, if (at == 0) .93f else .86f, i < w.there.size && at == 0 || i < w.there.size && s.touchable(n).clickable && l.trim().split(' ').size <= name.split(' ').size + 3, label) }
                break
            }
        }
        return best
    }
}
