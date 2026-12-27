package dev.tara.app.data

import dev.tara.engine.About
import dev.tara.engine.Act
import dev.tara.engine.Moment
import dev.tara.engine.RingMode
import dev.tara.engine.Routine
import dev.tara.engine.Sound
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** How a step ended. Tara only says [DONE] after reading the result back from the phone. */
@Serializable
enum class Status {
    DONE,
    /** Another app has it now, with everything filled in. Tara can't see what happens there. */
    SENT,
    /** Something has to be allowed or chosen first. */
    NEEDS,
    FAILED, STOPPED, UNDONE
}

/** What Tara has to be allowed to do before a step can work. Each is asked for at the moment it is needed, never before. */
@Serializable
enum class Need {
    SETTINGS, QUIET, NOTICES, HANDS, CONTACTS, CALLS, CALENDAR, MIC, POST, ALARMS, BLUETOOTH, PLACE, CAMERA, PHOTOS, ONLINE, MODEL, /** Not being put to sleep by the phone to save battery. */ STAY
}

/** Exactly how to put something back. Raw values, so 7 of 15 volume steps returns to 7 and not to "about 47%". */
@Serializable
sealed interface Undo {
    @Serializable @SerialName("acts") data class Replay(val acts: List<Act>) : Undo
    @Serializable @SerialName("stream") data class Stream(val sound: Sound, val index: Int, val muted: Boolean) : Undo
    @Serializable @SerialName("bright") data class Bright(val raw: Int, val auto: Boolean) : Undo
    @Serializable @SerialName("sleep") data class Sleep(val millis: Int) : Undo
    @Serializable @SerialName("ringer") data class Ringer(val mode: RingMode) : Undo
    @Serializable @SerialName("timer") data class DropTimer(val id: Long) : Undo
    @Serializable @SerialName("timers") data class PutTimers(val timers: List<Countdown>) : Undo
    @Serializable @SerialName("task") data class DropTask(val id: Long) : Undo
    /** An alarm in the clock app that wasn't there before. */
    @Serializable @SerialName("alarm") data class DropAlarm(val hour: Int, val minute: Int) : Undo
    @Serializable @SerialName("events") data class DropEvents(val ids: List<Long>) : Undo
    @Serializable @SerialName("memo") data class DropMemo(val id: Long) : Undo
    @Serializable @SerialName("memos") data class PutMemos(val memos: List<Memo>) : Undo
    @Serializable @SerialName("routine") data class DropRoutine(val id: String) : Undo
    /** A routine as it was before it was switched off or deleted. */
    @Serializable @SerialName("unroutine") data class PutRoutine(val was: Routine) : Undo
    /** A reminder that was deleted. */
    @Serializable @SerialName("untask") data class PutTask(val was: Task) : Undo
    @Serializable @SerialName("clip") data class Clip(val text: String?) : Undo
    @Serializable @SerialName("unknow") data class Unknow(val text: String) : Undo
    /** What was on the picture at hand before. */
    @Serializable @SerialName("dabs") data class Dabs(val id: Long, val was: List<dev.tara.engine.Dab>) : Undo
    /** What a text box in another app said before Tara changed it. */
    @Serializable @SerialName("text") data class Text(val app: String, val was: String, val now: String) : Undo
    @Serializable @SerialName("all") data class All(val each: List<Undo>) : Undo
}

/** Something that can be read or tapped under a result, such as one notification or one event. Never written to the log. */
data class Row(val title: String, val sub: String? = null, val say: String? = null, val id: Long = 0, val done: Boolean? = null)

/** A choice Tara can't make for someone, such as which Rahul. */
data class Pick(val ask: String, val options: List<Row>, /** Said on the button that takes none of them. */ val none: String = "None of these")

@Serializable
data class Outcome(
    val act: Act,
    val status: Status,
    val big: String,
    val small: String? = null,
    val undo: Undo? = null,
    val need: Need? = null,
    @Transient val rows: List<Row> = emptyList(),
    /** The file with the drawing this made. */
    val art: String? = null,
    /** A finished email, for opening in the mail app. */
    @Transient val mail: Mail? = null,
) {
    /** Nothing was done here. Somebody is told to be careful, and a tick would be the wrong sign for that. */
    val warns get() = act == Act.Trust && big.startsWith("Careful")
}

class Mail(val who: String?, val subject: String?, val body: String)

@Serializable enum class By { YOU, VOICE, ROUTINE, TRIGGER, MODEL }

/** One line of the diary: what was asked, what Tara did, and what the phone said afterwards. */
@Serializable
data class Entry(
    val id: Long,
    val at: Long,
    val text: String,
    val acts: List<Act>,
    val outcomes: List<Outcome>,
    val by: By = By.YOU,
    /** From pressing send to the last result, in milliseconds. */
    val ms: Int = 0,
    /** Name of the routine or trigger that started it. */
    val why: String? = null,
    /** Whether a model on the internet had a part in it. Unknown for what was written down before Tara kept track. */
    val away: Boolean? = null,
    /** What Tara did inside an app, one line for each step. A step that didn't work starts with an exclamation mark. */
    val steps: List<String> = emptyList(),
) {
    val status: Status get() = outcomes.lastOrNull { it.status != Status.DONE }?.status ?: Status.DONE
    val canUndo get() = outcomes.any { it.undo != null && it.status != Status.UNDONE }
}

/** One thing said in a conversation, by the person or by Tara. */
@Serializable data class Turn(val mine: Boolean, val text: String)

/** A conversation that can be picked up again. */
@Serializable data class Chat(val id: Long, val at: Long, val turns: List<Turn>) { val title get() = turns.firstOrNull { it.mine }?.text.orEmpty() }

@Serializable data class Memo(val id: Long, val text: String, val list: String? = null, val at: Long = 0, val done: Boolean = false)

/** A timer. While it runs only [ends] matters, while it is paused only [left] does. */
@Serializable data class Countdown(val id: Long, val total: Long, val label: String? = null, val ends: Long = 0, val left: Long? = null, val rang: Boolean = false) {
    fun remaining(now: Long) = left ?: (ends - now).coerceAtLeast(0)
    val paused get() = left != null
}

@Serializable data class Watch(val started: Long = 0, val kept: Long = 0, val running: Boolean = false) {
    fun elapsed(now: Long) = kept + if (running) (now - started).coerceAtLeast(0) else 0
}

/** Something Tara will do by herself later: remind, run a few acts, or put a setting back. */
@Serializable
data class Task(
    val id: Long, val at: Long, val text: String, val moment: Moment, val acts: List<Act> = emptyList(), val restore: List<Undo> = emptyList(), val ring: Boolean = false, val made: Long = 0
) {
    val reminder get() = acts.isEmpty() && restore.isEmpty()
    val repeats get() = moment.days.isNotEmpty() || moment.every != null
}

@Serializable data class Clocks(val timers: List<Countdown> = emptyList(), val watch: Watch = Watch(), val tasks: List<Task> = emptyList(), /** Wall clock minus uptime, to notice when someone changes the time. */ val skew: Long = 0)

/** A request FreeAI worked out once. From then on the phone does it alone, just as [acts] say. */
@Serializable data class Lesson(val text: String, val acts: List<Act>, val at: Long, val runs: Int = 0, /** Its owner said that this is what it means. */ val mine: Boolean = false) {
    /** Done by working inside an app, step by step. */
    val inside get() = acts.any { it is Act.Touch }
}

/** One time something left the phone. */
@Serializable data class Trip(val at: Long, val to: String, val why: String, val bytes: Int, val what: String, val ok: Boolean = true)

@Serializable enum class Look { SYSTEM, LIGHT, DARK }

/** Which model to use. The key is not here, it lives in the vault. */
@Serializable data class Link(
    val provider: String, val url: String, val model: String, val sight: Boolean = false,
    /** Other models that passed the same test, tried next when this one is busy. */
    val spare: List<String> = emptyList(),
    /** How soon its first words came when it was tested, in milliseconds. */
    val first: Int = 0,
    /** The one that finds its way around apps best, which isn't always the quickest to answer. */
    val work: String? = null,
    /** One that understands pictures, if the service has any at the moment. */
    val eyes: String? = null,
)

@Serializable
data class Prefs(
    val look: Look = Look.SYSTEM,
    val calm: Boolean = false,
    val companion: Boolean = true,
    /** Whether a message waits for a yes before it goes out. */
    val sendAsk: Boolean = true,
    /** Listening and watching until someone presses pause. */
    val awake: Boolean = false,
    /** She only answers to her name, for noisy places. */
    val byName: Boolean = false,
    /** Nothing is pressed or typed inside an app without a yes. */
    val careful: Boolean = false,
    /** Lets Tara's own shortcuts start a routine, and nobody else's. */
    val pass: String = "",
    /** Things to keep in mind when FreeAI helps, in the person's own words. */
    val know: List<String> = emptyList(),
    /** Apps whose pieces have to be dragged, because they ignore taps. */
    val drags: Set<String> = emptySet(),
    val language: String = "en-IN",
    val online: Boolean = false,
    /** The rough area a routine asks the weather for, to about 10 km. Android gives none while nobody is looking at the phone. */
    val area: String? = null,
    /** Whether she warns about messages that look like a trick. */
    val wary: Boolean = true,
    /** Looks for a new version of herself when she is opened, and about once a day. */
    val fresh: Boolean = true,
    /** Whether she draws maps of apps while they are used. */
    val maps: Boolean = true,
    val link: Link? = null,
    /** Parts of the phone the person has said FreeAI may be shown when they ask about them. */
    val shares: Set<About> = emptySet(),
    val met: Boolean = false,
    /** The question whether they like her: 0 not answered, 1 they went to give her a star, 2 no thanks. Asked once and never again. */
    val fond: Int = 0,
    /** When it was first asked. Whoever leaves it lying there for a week has answered as well. */
    val fondSince: Long = 0,
    /** Habits the person said no to. */
    val declined: List<String> = emptyList(),
    val firstUnlock: String = "",
    val seat: Float = .62f,
    /** Where pictures went last: the app for a post, for a story, and for giving one to somebody. */
    val places: Map<String, String> = emptyMap(),
    val left: Boolean = false,
) {
    /** The English she listens for. Whoever chose another language in an earlier version is back to English. */
    val tongue: String get() = if (language.startsWith("en")) language else "en-IN"
}

@Serializable data class Shelved(val routines: List<Routine> = emptyList())
