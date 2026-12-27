package dev.tara.app.phone

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import dev.tara.app.Tara
import dev.tara.app.data.Clocks
import dev.tara.app.data.Countdown
import dev.tara.app.data.Store
import dev.tara.app.data.Task
import dev.tara.app.data.Undo
import dev.tara.app.data.Watch
import dev.tara.app.run.Runner
import dev.tara.engine.Act
import dev.tara.engine.Moment
import dev.tara.engine.Trigger
import dev.tara.engine.next
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

/** Tara's own timers, stopwatch, reminders and things to do later. They survive a restart and a changed clock. */
class Clockwork(private val context: Context, private val store: Store, private val post: Post) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    val state get() = store.clocks.flow
    private val now get() = System.currentTimeMillis()

    val exact get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    // Ids are times, bumped so that two made in the same millisecond still differ.
    private var lastId = 0L
    @Synchronized private fun id(): Long { lastId = maxOf(lastId + 1, now); return lastId }

    private fun change(f: (Clocks) -> Clocks) = store.clocks.change { f(it).copy(skew = now - SystemClock.elapsedRealtime()) }

    // ---- Timers ----

    fun timer(seconds: Long, label: String?): Countdown {
        val t = Countdown(id(), seconds * 1000, label, ends = now + seconds * 1000)
        change { it.copy(timers = it.timers.filterNot { x -> x.rang } + t) }
        arm(t); post.timer(t)
        return t
    }

    fun find(id: Long) = state.value.timers.firstOrNull { it.id == id }
    /** The one people mean by "the timer": whichever is ringing, else whichever ends first. */
    fun current(paused: Boolean? = null) = state.value.timers.filter { paused == null || it.paused == paused }.minWithOrNull(compareBy({ !it.rang }, { it.remaining(now) }))

    private fun swap(t: Countdown) { change { c -> c.copy(timers = c.timers.map { if (it.id == t.id) t else it }) } }

    fun pause(id: Long) = find(id)?.takeIf { !it.paused && !it.rang }?.let { t -> t.copy(left = t.remaining(now)).also { swap(it); disarm(Bell.RING, id); post.timer(it) } }
    fun resume(id: Long) = find(id)?.takeIf { it.paused }?.let { t -> t.copy(ends = now + t.left!!, left = null).also { swap(it); arm(it); post.timer(it) } }
    fun add(id: Long, seconds: Long) = find(id)?.let { t ->
        val more = seconds * 1000
        val n = when {
            t.rang -> t.copy(total = more, ends = now + more, rang = false)
            t.paused -> t.copy(total = t.total + more, left = (t.left!! + more).coerceAtLeast(1000))
            else -> t.copy(total = t.total + more, ends = (t.ends + more).coerceAtLeast(now + 1000))
        }
        swap(n); post.clear(post.slot(id)); if (!n.paused) arm(n); post.timer(n); n
    }
    fun stop(id: Long) { change { c -> c.copy(timers = c.timers.filter { it.id != id }) }; disarm(Bell.RING, id); post.clear(post.slot(id)) }

    fun ring(id: Long) {
        val t = find(id) ?: return
        if (t.paused || t.rang) return
        if (t.ends - now > 1500) { arm(t); return }
        t.copy(rang = true).let { swap(it); post.clear(post.slot(id)); post.ring(it) }
    }

    fun put(timers: List<Countdown>) { state.value.timers.forEach { stop(it.id) }; change { it.copy(timers = timers) }; timers.forEach { if (!it.rang) { if (!it.paused) arm(it); post.timer(it) } } }

    // ---- Stopwatch ----

    fun watch(f: (Watch) -> Watch) = change { it.copy(watch = f(it.watch)) }.watch
    fun startWatch() = watch { if (it.running) it else it.copy(started = now, running = true) }
    fun pauseWatch() = watch { if (it.running) it.copy(kept = it.elapsed(now), running = false) else it }
    fun resetWatch() = watch { Watch() }

    // ---- Later ----

    fun later(text: String, moment: Moment, acts: List<Act> = emptyList(), restore: List<Undo> = emptyList(), ring: Boolean = false): Task {
        val at = moment.next(LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val t = Task(id(), at, text, moment, acts, restore, ring, now)
        change { it.copy(tasks = (it.tasks + t).sortedBy { x -> x.at }) }
        arm(t)
        return t
    }

    /** Puts back a task that was taken away. If its time has gone by meanwhile, it comes the next time, or not at all. */
    fun put(t: Task): Boolean {
        val u = if (t.at > now) t else if (t.repeats) t.copy(at = t.moment.next(LocalDateTime.now().plusSeconds(1)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()) else return false
        change { c -> c.copy(tasks = (c.tasks.filter { it.id != t.id } + u).sortedBy { it.at }) }; arm(u); return true
    }

    fun drop(id: Long) { change { c -> c.copy(tasks = c.tasks.filter { it.id != id }) }; disarm(Bell.TASK, id); post.clear(post.slot(id)) }
    fun task(id: Long) = state.value.tasks.firstOrNull { it.id == id }

    /** A task's time has come. Repeating ones are set again first, so a crash can't end the series. */
    suspend fun fire(id: Long) {
        val t = task(id) ?: return
        if (t.at - now > 2000) { arm(t); return }
        if (t.repeats) {
            val next = t.copy(at = t.moment.next(LocalDateTime.now().plusSeconds(1)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
            change { c -> c.copy(tasks = c.tasks.map { if (it.id == id) next else it }.sortedBy { it.at }) }
            arm(next)
        } else change { c -> c.copy(tasks = c.tasks.filter { it.id != id }) }
        when {
            t.restore.isNotEmpty() -> Tara.runner.restoreAlone(t)
            t.acts.isNotEmpty() -> Tara.runner.alone(t.acts, t.text)
            else -> post.remind(t)
        }
    }

    fun snooze(text: String, seconds: Long, ring: Boolean) = later(text, Moment(inSeconds = seconds), ring = ring)

    // ---- Android's alarm clock ----

    private fun arm(t: Countdown) = arm(t.ends, Bell.intent(context, Bell.RING, t.id), t.ends - now > 45 * 60_000)
    private fun arm(t: Task) = arm(t.at, Bell.intent(context, Bell.TASK, t.id), t.ring)
    private fun arm(at: Long, go: PendingIntent, clock: Boolean) = try {
        when {
            !exact -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, go)
            clock -> alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, go), go)
            else -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, go)
        }
    } catch (e: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, go) }
    private fun disarm(what: String, id: Long) = alarms.cancel(Bell.intent(context, what, id))

    /** Routines that start at a time of day. */
    fun schedule() {
        val on = store.routines.value.routines.filter { it.on && it.trigger is Trigger.At }
        val known = context.getSharedPreferences("armed", Context.MODE_PRIVATE)
        known.getStringSet("ids", emptySet())!!.forEach { alarms.cancel(Bell.routine(context, it)) }
        for (r in on) {
            val t = r.trigger as Trigger.At
            val at = Moment(time = t.time, days = t.days).next(LocalDateTime.now().plusSeconds(1)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            arm(at, Bell.routine(context, r.id), false)
        }
        known.edit().putStringSet("ids", on.map { it.id }.toSet()).apply()
    }

    fun nextRun(t: Trigger.At): LocalDateTime = Moment(time = t.time, days = t.days).next(LocalDateTime.now())

    /** After a restart, an update or a changed clock: set everything again and catch up on what was missed. */
    suspend fun wake(moved: Boolean = false) {
        if (moved) {
            val c = state.value
            val shift = (now - SystemClock.elapsedRealtime()) - c.skew
            if (c.skew != 0L && abs(shift) > 2000) change { x -> x.copy(timers = x.timers.map { if (it.paused) it else it.copy(ends = it.ends + shift) }, watch = x.watch.let { w -> if (w.running) w.copy(started = w.started + shift) else w }) }
        }
        val c = state.value
        for (t in c.timers) if (!t.rang) { if (t.paused) post.timer(t) else if (t.ends <= now) ring(t.id) else { arm(t); post.timer(t) } }
        for (t in c.tasks) {
            // A time of day means that time on the new clock. A delay already became a fixed moment.
            val u = if (moved && t.moment.inSeconds == null && t.at > now) t.copy(at = t.moment.next(LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()) else t
            if (u != t) change { x -> x.copy(tasks = x.tasks.map { if (it.id == t.id) u else it }) }
            if (u.at <= now) fire(u.id) else arm(u)
        }
        schedule()
    }

    companion object { fun local(at: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()) }
}

/** Android wakes Tara here for timers, tasks, routines, restarts and notification buttons. */
class Bell : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val clock = Tara.clock
        val id = intent.getLongExtra("id", 0)
        val by = intent.getLongExtra("by", 60)
        when (intent.action) {
            RING -> clock.ring(id)
            PAUSE -> clock.pause(id)
            RESUME -> clock.resume(id)
            MORE -> clock.add(id, 60)
            STOP -> clock.stop(id)
            DONE -> Tara.post.clear(Tara.post.slot(id))
            SLEEP -> Tara.wake(false)
            SAY -> intent.getStringExtra("say")?.let { Tara.runner.run(Tara.read(it)) }
            Runner.UNDO -> { Tara.post.clear(Tara.post.slot(id)); Tara.runner.undo(id) }
            SNOOZE -> { Tara.post.clear(Tara.post.slot(id)); intent.getStringExtra("text")?.let { clock.snooze(it, by, false) } }
            else -> {
                val wait = goAsync()
                Tara.scope.launch {
                    try {
                        withTimeoutOrNull(25_000) {
                            when (intent.action) {
                                TASK -> clock.fire(id)
                                ROUTINE -> { clock.schedule(); intent.getStringExtra("routine")?.let { Tara.runner.triggered(it) } }
                                Intent.ACTION_BOOT_COMPLETED -> clock.wake()
                                Intent.ACTION_MY_PACKAGE_REPLACED -> { clock.wake(); Tara.updater.back(false) }
                                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> clock.wake(moved = true)
                                else -> Log.w("Tara", "Unexpected wake-up ${intent.action}")
                            }
                        }
                    } finally { wait.finish() }
                }
            }
        }
    }

    companion object {
        const val RING = "ring"; const val PAUSE = "pause"; const val RESUME = "resume"; const val MORE = "more"; const val STOP = "stop"; const val DONE = "done"; const val SAY = "say"; const val SLEEP = "sleep"; const val SNOOZE = "snooze"; const val TASK = "task"; const val ROUTINE = "routine"

        fun intent(c: Context, what: String, id: Long, by: Long = 0, text: String? = null): PendingIntent = PendingIntent.getBroadcast(c, (what.hashCode() * 31 + id).toInt(),
            Intent(c, Bell::class.java).setAction(what).putExtra("id", id).putExtra("by", by).apply { text?.let { putExtra("text", it) } }.addFlags(Intent.FLAG_RECEIVER_FOREGROUND), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun routine(c: Context, id: String): PendingIntent = PendingIntent.getBroadcast(c, id.hashCode(), Intent(c, Bell::class.java).setAction(ROUTINE).putExtra("routine", id).addFlags(Intent.FLAG_RECEIVER_FOREGROUND), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
