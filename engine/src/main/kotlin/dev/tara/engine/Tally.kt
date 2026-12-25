package dev.tara.engine

/** How well she really does, counted from her own diary. Nothing is left out because it looks bad. */
class Tally(val all: Int, val worked: Int, /** Of those that failed, how many only waited for a permission or somebody's yes. */ val waited: Int, val alone: Int, /** The usual time for something the phone does itself, and for work inside an app, in milliseconds. */ val quick: Int?, val inside: Int?, val spoken: Int, val apps: List<App>, val trouble: List<Pair<String, Int>>, /** Taps somebody would have needed. */ val taps: Int) {
    class App(val name: String, val all: Int, val worked: Int, val ms: Int?)
    class Row(val at: Long, val worked: Boolean, val waiting: Boolean, val ms: Int, val away: Boolean, val spoken: Boolean, val app: String?, val steps: Int, val why: String?, val hers: Boolean = true)
    val share: Int get() = if (all - waited <= 0) 100 else (worked * 100f / (all - waited)).toInt()

    companion object {
        private fun middle(l: List<Int>) = l.filter { it > 0 }.sorted().let { if (it.size < 3) null else it[it.size / 2] }
        fun of(rows: List<Row>): Tally {
            val r = rows.filter { it.hers }; val inside = r.filter { it.app != null && it.steps > 0 }
            return Tally(r.size, r.count { it.worked }, r.count { !it.worked && it.waiting }, r.count { !it.away }, middle(r.filter { it.worked && it.steps == 0 && !it.away && it.ms < 20_000 }.map { it.ms }), middle(inside.filter { it.worked }.map { it.ms }), r.count { it.spoken },
                inside.groupBy { it.app!! }.map { (a, l) -> App(a, l.size, l.count { it.worked }, middle(l.filter { it.worked }.map { it.ms })) }.sortedByDescending { it.all }.take(6),
                r.filter { !it.worked && !it.waiting && it.why != null }.groupingBy { it.why!!.trim().take(90) }.eachCount().toList().sortedByDescending { it.second }.take(4), inside.filter { it.worked }.sumOf { it.steps } + r.count { it.worked && it.steps == 0 } * 2)
        }
    }
}
