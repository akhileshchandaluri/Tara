package dev.tara.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The seven families of things Tara does. The app gives each one its own colour. */
@Serializable
enum class Domain { TIME, LIGHT, SOUND, PEOPLE, PLACES, APPS, ANSWERS }

@Serializable
enum class Switch { ON, OFF, TOGGLE }

/** An absolute percentage, or a change in percentage points when [relative]. */
@Serializable
data class Level(val percent: Int, val relative: Boolean = false) {
    fun from(current: Int) = (if (relative) current + percent else percent).coerceIn(0, 100)
}

/**
 * When something should happen. A delay is kept as a delay, and a bare time stays a bare time,
 * so a saved routine means the same thing tomorrow as it does today.
 */
@Serializable
data class Moment(
    val inSeconds: Long? = null,
    val date: String? = null,
    val time: String? = null,
    /** ISO weekdays, 1 is Monday. Empty means once. */
    val days: Set<Int> = emptySet(),
    /** Seconds between repeats, for "every 2 hours". Keeps to waking hours. */
    val every: Long? = null,
)

@Serializable enum class Sound(val label: String) {
    MEDIA("Media"), RING("Ring"), ALARM("Alarm"), NOTIFICATION("Notification"), CALL("Call")
}

@Serializable enum class RingMode { NORMAL, VIBRATE, SILENT }

@Serializable enum class MediaOp { PLAY, PAUSE, TOGGLE, NEXT, PREVIOUS, FORWARD, REWIND }

@Serializable enum class ClockOp { START, STOP, PAUSE, RESUME, ADD, SHOW, SNOOZE }

@Serializable enum class Channel(val label: String) {
    SMS("SMS"), WHATSAPP("WhatsApp"), TELEGRAM("Telegram"), SIGNAL("Signal")
}

@Serializable enum class Travel { ANY, DRIVE, WALK, TRANSIT, BIKE }

@Serializable enum class Radio(val label: String) {
    WIFI("Wi-Fi"), BLUETOOTH("Bluetooth"), MOBILE_DATA("Mobile data"), AIRPLANE("Airplane mode"),
    HOTSPOT("Hotspot"), LOCATION("Location"), BATTERY_SAVER("Battery saver"), DARK_MODE("Dark theme"),
    AUTO_ROTATE("Auto-rotate"), NFC("NFC"), NIGHT_LIGHT("Night light"), DATA_SAVER("Data saver")
}

@Serializable enum class Page(val label: String) {
    MAIN("Settings"), INTERNET("Internet settings"), WIFI("Wi-Fi settings"), BLUETOOTH("Bluetooth settings"),
    DISPLAY("Display settings"), SOUND("Sound settings"), BATTERY("Battery settings"), STORAGE("Storage settings"),
    APPS("App settings"), LOCATION("Location settings"), SECURITY("Security settings"), PRIVACY("Privacy settings"),
    ACCESSIBILITY("Accessibility settings"), LANGUAGE("Language settings"), DATE("Date and time settings"),
    ABOUT("About phone"), DEVELOPER("Developer options"), NOTIFICATIONS("Notification settings"),
    KEYBOARD("Keyboard settings"), DATA("Data usage"), HOTSPOT("Hotspot settings"), NFC("NFC settings"),
    VPN("VPN settings"), WALLPAPER("Wallpaper"), ACCOUNTS("Accounts"), PRINT("Printing"), CAST("Cast"),
    DEFAULT_APPS("Default apps"), AIRPLANE("Airplane mode settings"), BATTERY_SAVER("Battery saver settings"),
    DO_NOT_DISTURB("Do Not Disturb settings"), UPDATE("System update"),
    CALLS("Recent calls"), APP_UPDATES("App updates")
}

@Serializable enum class Key(val label: String) {
    HOME("Home screen"), BACK("Go back"), RECENTS("Recent apps"), NOTIFICATIONS("Notifications"),
    QUICK_SETTINGS("Quick Settings"), POWER("Power menu"), LOCK("Lock the phone"), SCREENSHOT("Take a screenshot"),
    SPLIT("Split screen"), LAST_APP("The app before"), KEYBOARD("Hide the keyboard"), ALL_APPS("All apps"),
    WIDE("Full screen"), NARROW("Leave full screen"), CLEAR("Close all apps"), ANSWER("Answer the call"), HANGUP("End the call")
}

@Serializable enum class Fact {
    BATTERY, STORAGE, MEMORY, NETWORK, TIME, DATE, DEVICE, UPTIME, NEXT_ALARM, VOLUME, NOW_PLAYING, RADIO, /** What Tara did lately, and why. */ DEEDS
}

@Serializable enum class Shot { PHOTO, SELFIE, VIDEO, SCAN }

/** Which picture is meant when nobody is to take a new one. */
@Serializable enum class Taken { LAST, SCREENSHOT, CHOOSE }

@Serializable enum class Way { UP, DOWN, LEFT, RIGHT, TOP, BOTTOM }

@Serializable enum class InboxOp { READ, CLEAR, FROM }

@Serializable enum class Money { INR, USD, EUR, GBP, JPY, AUD, CAD, SGD, CHF, CNY, NZD, HKD, SEK, NOK, DKK, KRW, THB, MYR, IDR, PHP, ZAR, BRL, MXN, TRY, PLN, ILS }

/** How much say the person gets before Tara acts. */
enum class Care {
    /** Harmless or reversible. Runs at once. */
    FREE,
    /** Opens another app with everything filled in. The person finishes it there. */
    HANDOFF,
    /** Reaches another person or can't be taken back. Always asks first. */
    ASK
}

/**
 * Everything Tara can do on the phone. Parsers, routines, the agent and the screen all speak in Acts,
 * so nothing outside this list can ever be dispatched.
 */
@Serializable
sealed interface Act {

    // Light
    @Serializable @SerialName("torch") data class Torch(val to: Switch) : Act
    @Serializable @SerialName("brightness") data class Brightness(val level: Level? = null, val auto: Boolean? = null) : Act
    @Serializable @SerialName("timeout") data class ScreenTimeout(val seconds: Long) : Act

    // Sound
    @Serializable @SerialName("volume") data class Volume(val level: Level, val sound: Sound = Sound.MEDIA) : Act
    @Serializable @SerialName("ringer") data class Ringer(val mode: RingMode) : Act
    @Serializable @SerialName("mute") data class Mute(val to: Switch, val sound: Sound = Sound.MEDIA) : Act
    @Serializable @SerialName("quiet") data class Quiet(val to: Switch) : Act
    @Serializable @SerialName("media") data class Media(val op: MediaOp, /** How far to skip. */ val seconds: Int? = null) : Act { override fun toString() = if (seconds == null) "Media(op=$op)" else "Media(op=$op, seconds=$seconds)" }
    @Serializable @SerialName("play") data class Play(val query: String, val site: Site? = null) : Act

    // Time
    @Serializable @SerialName("timer") data class Timer(val seconds: Long, val label: String? = null) : Act
    @Serializable @SerialName("timer_control") data class TimerControl(val op: ClockOp, val seconds: Long = 0) : Act
    @Serializable @SerialName("stopwatch") data class Stopwatch(val op: ClockOp) : Act
    @Serializable @SerialName("alarm") data class Alarm(
        val hour: Int, val minute: Int, val days: Set<Int> = emptySet(), val label: String? = null
    ) : Act
    @Serializable @SerialName("alarms") data class Alarms(val op: ClockOp = ClockOp.SHOW) : Act
    @Serializable @SerialName("remind") data class Remind(val text: String, val at: Moment, /** Sounds like an alarm until it is stopped. */ val ring: Boolean = false) : Act
    @Serializable @SerialName("event") data class Event(val title: String, val at: Moment? = null, val place: String? = null) : Act
    @Serializable @SerialName("agenda") data class Agenda(val inDays: Int = 0) : Act

    // People
    @Serializable @SerialName("call") data class Call(val who: String, val speaker: Boolean = false, val video: Boolean = false) : Act
    @Serializable @SerialName("message") data class Message(
        val who: String? = null, val text: String? = null, val via: Channel = Channel.SMS
    ) : Act
    @Serializable @SerialName("mail") data class Mail(
        val who: String? = null, val subject: String? = null, val body: String? = null
    ) : Act
    @Serializable @SerialName("inbox") data class Inbox(val op: InboxOp, val who: String? = null) : Act
    @Serializable @SerialName("reply") data class Reply(val who: String? = null, val text: String) : Act
    @Serializable @SerialName("code") data object CopyCode : Act
    @Serializable @SerialName("share") data class Share(val text: String) : Act

    // Places
    @Serializable @SerialName("directions") data class Directions(val to: String, val by: Travel = Travel.ANY) : Act
    @Serializable @SerialName("place") data class Place(val query: String) : Act
    @Serializable @SerialName("weather") data class Weather(val place: String? = null, val inDays: Int = 0) : Act

    // Apps and the phone itself
    @Serializable @SerialName("open") data class Open(val app: String, val id: String? = null) : Act
    @Serializable @SerialName("app_info") data class AppInfo(val app: String, val id: String? = null) : Act
    @Serializable @SerialName("uninstall") data class Uninstall(val app: String, val id: String? = null) : Act
    @Serializable @SerialName("search") data class Search(val query: String, val site: Site = Site.WEB) : Act
    @Serializable @SerialName("link") data class Link(val url: String) : Act
    @Serializable @SerialName("settings") data class Settings(val page: Page) : Act
    @Serializable @SerialName("toggle") data class Toggle(val what: Radio, val to: Switch) : Act
    @Serializable @SerialName("press") data class Press(val key: Key) : Act
    @Serializable @SerialName("camera") data class Camera(val shot: Shot = Shot.PHOTO) : Act

    // pictures
    /** Takes a picture herself and keeps it at hand for what comes next. */
    @Serializable @SerialName("snap") data class Snap(val self: Boolean = false, /** Seconds to get ready, if somebody asked for them. */ val after: Int? = null) : Act { override fun toString() = if (after == null) "Snap(self=$self)" else "Snap(self=$self, after=$after)" }
    /** Takes up a picture that is there already. */
    @Serializable @SerialName("fetch") data class Fetch(val from: Taken = Taken.LAST) : Act
    /** Changes the picture at hand, in the words it was asked for. */
    @Serializable @SerialName("edit") data class Edit(val how: String) : Act
    /** Puts the picture at hand, or only [words], where others can see it. [spot] is a part of the app, such as the story. */
    @Serializable @SerialName("post") data class Post(val app: String? = null, val id: String? = null, val words: String? = null, val spot: String? = null, val picture: Boolean = true) : Act
    /** Gives the picture at hand to someone. */
    @Serializable @SerialName("give") data class Give(val who: String? = null, val app: String? = null, val id: String? = null, val words: String? = null) : Act
    /** Leaves the picture at hand in the gallery, and nothing more. */
    @Serializable @SerialName("keep") data object Keep : Act

    // Whatever is on screen
    @Serializable @SerialName("tap") data class Tap(val label: String, val hold: Boolean = false) : Act
    @Serializable @SerialName("type") data class Type(val text: String, val into: String? = null, val submit: Boolean = false) : Act
    @Serializable @SerialName("scroll") data class Scroll(val way: Way, /** How many screens. 0 is only a little. */ val much: Int = 1, /** Goes on by itself until someone says stop. */ val steady: Boolean = false, /** -1 is slow and 1 is fast. */ val pace: Int = 0) : Act
    /** Two fingers, apart to come closer and together to step back. [much] works as in [Scroll]. */
    @Serializable @SerialName("zoom") data class Zoom(val into: Boolean, val much: Int = 1) : Act
    @Serializable @SerialName("read") data object ReadScreen : Act
    /** "Is this a scam?" */
    @Serializable @SerialName("trust") data object Trust : Act
    /** Takes the words out of a picture that is open, a photo of a page or a poster, and copies them. */
    @Serializable @SerialName("letters") data object Letters : Act
    /** Finds a screenshot by what is written on it. */
    @Serializable @SerialName("shots") data class Shots(val ask: String) : Act
    /** Reads a bill, a timetable or an invitation and does with it what [ask] says: reminders, alarms, the calendar. */
    @Serializable @SerialName("leaflet") data class Leaflet(val ask: String) : Act
    /** Reads the screen aloud. */
    @Serializable @SerialName("drag") data class Drag(val from: String, val to: String) : Act
    /** Scrolls until something comes into view. */
    @Serializable @SerialName("seek") data class Seek(val label: String) : Act
    /** Shows where something is and leaves the pressing to the person. */
    @Serializable @SerialName("point") data class Point(val label: String, val app: String? = null, val id: String? = null) : Act
    /** Puts a number on everything that can be pressed, so "tap 7" works where nothing has a name. */
    @Serializable @SerialName("numbers") data class Numbers(val to: Switch = Switch.ON) : Act
    /**
     * Anything that takes looking at an app and working in it, one look at a time. Without [app] it is about the app in
     * front. [or] is what the phone can do by itself when no model is connected.
     */
    @Serializable @SerialName("job") data class Job(val goal: String, val app: String? = null, val id: String? = null, val or: Act? = null, /** She only points at what comes next, and the person presses it. */ val show: Boolean = false, /** She walks through the app by herself to get to know it, and presses nothing that does something. */ val roam: Boolean = false, /** The same thing is looked for in all of these apps, and what it costs is held side by side. */ val among: List<String> = emptyList(), /** Back to the step of the last job where this was chosen. */ val back: String? = null, /** Only worth telling when it costs no more than this. */ val below: Double? = null) : Act { override fun toString() = "Job(goal=$goal, app=$app, id=$id, or=$or${if (show) ", show=true" else ""}${if (roam) ", roam=true" else ""}${if (among.isNotEmpty()) ", among=$among" else ""}${if (back != null) ", back=$back" else ""})" }
    /** Plays the game on the screen until it is over, or only shows the best move when [hint]. */
    @Serializable @SerialName("game") data class Game(val name: String? = null, val id: String? = null, val hint: Boolean = false, /** One move only, in the words it was asked for. */ val move: String? = null) : Act { override fun toString() = "Game(name=$name, id=$id, hint=$hint" + (if (move == null) ")" else ", move=$move)") }
    /** Draws a picture line by line: on Tara's own page, or with a finger on the canvas that is open when [here]. */
    @Serializable @SerialName("draw") data class Draw(val what: String, val here: Boolean = false, /** [what] changes the drawing that was just made. */ val again: Boolean = false, /** What was wrong with the last try, for drawing the same thing afresh. */ val wish: String? = null) : Act { override fun toString() = "Draw(what=$what, here=$here, again=$again" + (if (wish == null) ")" else ", wish=$wish)") }
    /** Keeps an eye on the screen and does [acts] once [what] has happened. Without acts, it says so. */
    @Serializable @SerialName("watch") data class Watch(val what: String, val acts: List<Act> = emptyList()) : Act
    /** One step recorded from a demonstration or learned from a finished agent run. */
    @Serializable @SerialName("touch") data class Touch(val step: SkillStep) : Act

    // Memory and answers
    @Serializable @SerialName("note") data class Note(val text: String, val list: String? = null) : Act
    @Serializable @SerialName("notes") data class Notes(val list: String? = null) : Act
    @Serializable @SerialName("forget") data class Forget(val text: String? = null, val list: String? = null) : Act
    @Serializable @SerialName("copy") data class Copy(val text: String) : Act
    @Serializable @SerialName("fact") data class Tell(val fact: Fact, val radio: Radio? = null) : Act
    @Serializable @SerialName("answer") data class Answer(val question: String, val value: String, val detail: String? = null) : Act
    @Serializable @SerialName("convert") data class Convert(val amount: Double, val from: Money, val to: Money) : Act
    @Serializable @SerialName("translate") data class Translate(val text: String, val to: String) : Act
    /** Coins, dice and picks are drawn when the act runs, so typing never changes the result. */
    @Serializable @SerialName("chance") data class Chance(val kind: ChanceKind, val options: List<String> = emptyList(), val from: Int = 1, val to: Int = 6, val times: Int = 1) : Act

    // Tara herself
    @Serializable @SerialName("wait") data class Wait(val seconds: Long) : Act
    /** Does [act] now and puts things back afterwards. */
    @Serializable @SerialName("briefly") data class Briefly(val act: Act, val until: Moment) : Act
    /** Does [acts] once, later. */
    /** Does [then] if it is so, and [other] if it isn't. */
    @Serializable @SerialName("either") data class Either(val whether: Whether, val then: List<Act>, val other: List<Act> = emptyList()) : Act
    @Serializable @SerialName("later") data class Later(val at: Moment, val acts: List<Act>) : Act
    @Serializable @SerialName("run") data class Run(val routine: String, val item: String? = null) : Act
    /** What she does by herself is shown, switched off, switched on or deleted. [ids] says which, and several without [all] mean that it isn't clear. */
    @Serializable @SerialName("plans") data class Plans(val op: PlanOp, val ids: List<String> = emptyList(), /** What it is called, or what was said for it when there is nothing like that. */ val name: String? = null, val all: Boolean = false, /** The words only nearly fit, so she asks before she does it. */ val check: Boolean = false, /** The new time, when it is moved. */ val to: Moment? = null) : Act
    @Serializable @SerialName("teach") data class Teach(val name: String? = null) : Act
    @Serializable @SerialName("automate") data class Automate(val trigger: Trigger, val acts: List<Act>, val text: String) : Act
    @Serializable @SerialName("self") data class Self(val op: SelfOp) : Act
    /**
     * Something only a model can answer. Text leaves the phone for this and for nothing else. [about] says which part
     * of the phone the question is about, so exactly that is read and sent, and the owner can be told beforehand.
     */
    @Serializable @SerialName("ask") data class Ask(val text: String, val about: About? = null, /** What she does instead when no model is connected. */ val or: Act? = null) : Act
    /** Changes the text in the box the person is typing in, and can put the old text back. */
    @Serializable @SerialName("rewrite") data class Rewrite(val how: String) : Act
    /** Writes a reply to a message. It is shown first and only sent after a yes. */
    @Serializable @SerialName("draft") data class Draft(val who: String? = null, val how: String? = null) : Act
    /** Writes a new email. It opens in the mail app, where the person checks and sends it. */
    @Serializable @SerialName("compose") data class Compose(val how: String, val who: String? = null, val or: Act? = null) : Act
    /** Something only the person may do, such as typing a password. Tara says so and leaves it alone. */
    @Serializable @SerialName("yours") data class Yours(val why: String) : Act
    /** Something to keep in mind whenever a model helps, such as which app to use for food. */
    @Serializable @SerialName("learn") data class Learn(val text: String) : Act
}

/** What on the phone a question can be about. */
@Serializable enum class About(val what: String) { SCREEN("this screen"), INBOX("your notifications"), CLIP("what you copied"), EARLIER("what was on your screen just now"), PICTURE("pictures of your screen"), /** The same picture, shown to Google Lens on this phone. */ LENS("the picture on your screen") }

@Serializable enum class SelfOp { UNDO, AGAIN, STOP, HELP, /** Stops listening and watching until woken. */ SLEEP, WAKE, /** Goes on with what was interrupted. */ GO_ON, /** Leaves the conversation so far behind. */ FRESH, /** A conversation of which nothing is kept. */ SECRET, /** Looks for a newer version of herself. */ UPDATE, /** The page where someone tells her maker something. */ FEEDBACK, /** Her page on GitHub, where people who like her leave a star. */ STAR }

@Serializable enum class ChanceKind { COIN, DICE, NUMBER, PICK }

val Act.domain: Domain
    get() = when (this) {
        is Act.Torch, is Act.Brightness, is Act.ScreenTimeout -> Domain.LIGHT
        is Act.Volume, is Act.Mute, is Act.Ringer, is Act.Quiet, is Act.Media, is Act.Play -> Domain.SOUND
        is Act.Timer, is Act.TimerControl, is Act.Stopwatch, is Act.Alarm, is Act.Alarms, is Act.Remind,
        is Act.Event, is Act.Agenda, is Act.Wait, is Act.Plans -> Domain.TIME
        is Act.Call, is Act.Message, is Act.Mail, is Act.Inbox, is Act.Reply, is Act.Draft, is Act.Compose, Act.CopyCode, is Act.Share, is Act.Post, is Act.Give -> Domain.PEOPLE
        is Act.Directions, is Act.Place, is Act.Weather -> Domain.PLACES
        is Act.Open, is Act.AppInfo, is Act.Uninstall, is Act.Search, is Act.Link, is Act.Settings, is Act.Toggle,
        is Act.Press, is Act.Camera, is Act.Tap, is Act.Type, is Act.Scroll, is Act.Zoom, Act.ReadScreen, Act.Trust, Act.Letters, is Act.Leaflet, is Act.Shots, is Act.Touch, is Act.Drag, is Act.Seek, is Act.Point,
        is Act.Numbers, is Act.Job, is Act.Game, is Act.Watch, is Act.Run, is Act.Teach -> Domain.APPS
        is Act.Draw, is Act.Snap, is Act.Fetch, is Act.Edit, Act.Keep -> Domain.PLACES
        is Act.Automate -> acts.firstOrNull()?.domain ?: Domain.TIME
        is Act.Either -> then.firstOrNull()?.domain ?: Domain.TIME
        is Act.Later -> acts.firstOrNull()?.domain ?: Domain.TIME
        is Act.Briefly -> act.domain
        is Act.Note, is Act.Notes, is Act.Forget, is Act.Copy, is Act.Tell, is Act.Answer, is Act.Convert,
        is Act.Translate, is Act.Chance, is Act.Self, is Act.Ask, is Act.Rewrite, is Act.Learn, is Act.Yours -> Domain.ANSWERS
    }

val Act.care: Care
    get() = when (this) {
        is Act.Call, is Act.Reply, is Act.Draft, is Act.Uninstall -> Care.ASK
        is Act.Forget -> if (text == null) Care.ASK else Care.FREE
        is Act.Plans -> if (all && ids.size > 1 && (op == PlanOp.DROP || op == PlanOp.OFF)) Care.ASK else Care.FREE
        is Act.Inbox -> if (op == InboxOp.CLEAR) Care.ASK else Care.FREE
        is Act.Later -> if (acts.any { it.care == Care.ASK }) Care.ASK else Care.FREE
        is Act.Either -> if ((then + other).any { it.care == Care.ASK }) Care.ASK else Care.FREE
        is Act.Message, is Act.Mail, is Act.Event, is Act.Share, is Act.Directions, is Act.Place, is Act.Search,
        is Act.Link, is Act.Translate, is Act.Play -> Care.HANDOFF
        else -> Care.FREE
    }

/** Acts that touch the current app, so they need it in front rather than Tara. */
/** Whether this step makes no sense when [before] didn't work. "Battery saver on, brightness 20%" are two things. "Open Maps and tap Start" is one. */
fun Act.leansOn(before: Act): Boolean {
    val pages = before.needsScreen || before is Act.Open || before is Act.Settings || before is Act.Camera || before is Act.Search || before is Act.Link || before is Act.Play || before is Act.Place || before is Act.Directions || before is Act.AppInfo
    val pictures = before is Act.Snap || before is Act.Fetch || before is Act.Edit
    return pages && (needsScreen || this is Act.Media) || pictures && (this is Act.Edit || this is Act.Post || this is Act.Give || this is Act.Keep || this is Act.Share)
}

val Act.needsScreen: Boolean
    get() = this is Act.Tap || this is Act.Type || this is Act.Scroll || this is Act.Zoom || this is Act.ReadScreen || this is Act.Letters || this is Act.Touch ||
        this is Act.Press || this is Act.Rewrite || (this is Act.Ask && about == About.SCREEN) || this is Act.Drag || this is Act.Seek || this is Act.Point || this is Act.Numbers ||
        this is Act.Job || this is Act.Game || this is Act.Watch || (this is Act.Draw && here)

/** Placeholder a routine fills in when it runs. */
const val ITEM = "{item}"
/** Stands for where the phone is. It becomes a link to the map when the message is written. */
const val WHERE_I_AM = "{here}"

/** Puts [item] into the text of an act. The kind of act can never change, whatever the text says. */
fun Act.fill(item: String): Act {
    fun String.f() = replace(ITEM, item)
    return when (this) {
        is Act.Play -> copy(query = query.f())
        is Act.Timer -> copy(label = label?.f())
        is Act.Alarm -> copy(label = label?.f())
        is Act.Remind -> copy(text = text.f())
        is Act.Event -> copy(title = title.f(), place = place?.f())
        is Act.Call -> copy(who = who.f())
        is Act.Message -> copy(who = who?.f(), text = text?.f())
        is Act.Mail -> copy(who = who?.f(), subject = subject?.f(), body = body?.f())
        is Act.Reply -> copy(who = who?.f(), text = text.f())
        is Act.Share -> copy(text = text.f())
        is Act.Directions -> copy(to = to.f())
        is Act.Place -> copy(query = query.f())
        is Act.Weather -> copy(place = place?.f())
        is Act.Search -> copy(query = query.f())
        is Act.Tap -> copy(label = label.f())
        is Act.Type -> copy(text = text.f())
        is Act.Note -> copy(text = text.f())
        is Act.Copy -> copy(text = text.f())
        is Act.Translate -> copy(text = text.f())
        is Act.Touch -> copy(step = step.fill(item))
        is Act.Ask -> copy(text = text.f())
        is Act.Job -> copy(goal = goal.f())
        is Act.Draw -> copy(what = what.f())
        is Act.Edit -> copy(how = how.f())
        is Act.Post -> copy(words = words?.f())
        is Act.Give -> copy(who = who?.f(), words = words?.f())
        is Act.Compose -> copy(how = how.f())
        is Act.Later -> copy(acts = acts.map { it.fill(item) })
        is Act.Either -> copy(then = then.map { it.fill(item) }, other = other.map { it.fill(item) })
        is Act.Briefly -> copy(act = act.fill(item))
        else -> this
    }
}

/** True when the act still has a gap for the person to fill. */
fun Act.hasGap(): Boolean = fill("\u0000") != this

/** Words the person supplied freely. Used to tell "search cats and dogs" from two separate requests. */
val Act.freeText: String?
    get() = when (this) {
        is Act.Play -> query
        is Act.Remind -> text
        is Act.Event -> title
        is Act.Message -> text
        is Act.Mail -> listOfNotNull(subject, body).joinToString(" ")
        is Act.Reply -> text
        is Act.Share -> text
        is Act.Directions -> to
        is Act.Place -> query
        is Act.Weather -> place
        is Act.Search -> query
        is Act.Tap -> label
        is Act.Type -> text
        is Act.Note -> text
        is Act.Copy -> text
        is Act.Translate -> text
        is Act.Timer -> label
        is Act.Alarm -> label
        is Act.Call -> who
        is Act.Teach -> name
        is Act.Job -> goal
        is Act.Draw -> what
        is Act.Watch -> what
        is Act.Compose -> how
        is Act.Learn -> text
        is Act.Plans -> if (ids.isEmpty()) name else null
        is Act.Open -> if (id == null) app else null
        is Act.Later -> acts.mapNotNull { it.freeText }.joinToString(" ")
        is Act.Edit -> how
        is Act.Post -> words
        is Act.Give -> listOfNotNull(who, words).joinToString(" ").ifEmpty { null }
        else -> null
    }

/** Text written for another person or for later. Only an explicit "then" ends it. */
val Act.dictated: Boolean
    get() = this is Act.Message || this is Act.Reply || this is Act.Note || this is Act.Remind || this is Act.Type ||
        this is Act.Mail || this is Act.Translate || this is Act.Copy || this is Act.Share || this is Act.Event ||
        // What to do in an app is one errand from start to finish, however many "and"s it has.
        this is Act.Job || this is Act.Draw || this is Act.Compose || this is Act.Learn || this is Act.Watch
