package dev.tara.engine

import kotlinx.serialization.Serializable

/** How a model  has been doing lately: how often it answered at all, and how soon its first words came. */
@Serializable data class Form(val good: Float = 1f, val first: Float = 0f, val n: Int = 0, val at: Long = 0) {
    /** One more question put to it. [ms] is when its first words came, or how long it kept silent. */
    fun after(ok: Boolean, ms: Int, now: Long): Form {
        // What was so yesterday says little about now, so an old form is only a first guess.
        val old = now - at > FADE; val k = if (n == 0) 1f else if (old) .6f else maxOf(1f / (n + 1), .2f)
        return Form(good + ((if (ok) 1f else 0f) - good) * k, if (ms <= 0) first else if (first == 0f) ms.toFloat() else first + (ms - first) * k, if (old) 1 else n + 1, now)
    }
    companion object {
        const val FADE = 6 * 3_600_000L
        /**
         * The order to ask them in. What long trials have shown stays as it is, unless a model has clearly stopped answering or another
         * one is clearly quicker. Nothing is asked just to find out: the second one gets its turn whenever the first is slow.
         */
        fun order(routes: List<String>, known: Map<String, Form>, now: Long): List<String> {
            fun f(r: String) = known[r]?.takeIf { now - it.at < FADE }
            val (down, up) = routes.partition { r -> f(r)?.let { it.n >= 3 && it.good < .45f && now - it.at < 20 * 60_000 } == true }
            val lead = up.firstOrNull() ?: return routes; val a = f(lead)
            val better = if (a == null || a.n < 5 || a.first <= 0) null else up.drop(1).filter { r -> f(r)?.let { it.n >= 5 && it.good >= .9f && it.first > 0 && it.first * 1.6f < a.first } == true }.minByOrNull { f(it)!!.first }
            return (listOfNotNull(better) + up + down).distinct()
        }
        /** How long to wait for the first words before a second one is asked as well: longer than it usually takes, and never longer than [most]. */
        fun patience(f: Form?, most: Long, least: Long = 1300): Long = if (f == null || f.n < 4 || f.first <= 0) most else (f.first * 2.2f + 300).toLong().coerceIn(minOf(least, most), most)
    }
}
