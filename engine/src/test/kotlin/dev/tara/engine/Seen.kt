package dev.tara.engine

import java.util.concurrent.Executors

/** Puts questions about an open page to the real models: is it answered from the text, from general knowledge, or left to someone who can see or look further? Not part of the tests. */
object Seen {
    @JvmStatic fun main(a: Array<String>) {
        val cat = "App: Chrome\nupload.wikimedia.org/wikipedia/commons/3/3a/Cat03.jpg\nHome\nNew tab\n18"; val video = "App: YouTube\nI ate at every country's best restaurant\n@NickDiGiovanni  2.9 crore views  3 wk ago  ...more\nSubscribe\nComments 7.9K\nWhich country has the best food?\nRain sounds, 10 hours, Sleepy Clouds"; val shop = "App: Amazon\nTrail shoes, blue\n4.2 out of 5\n₹1,899\nIn stock\nDelivery Friday, 26 December\nAdd to cart"
        val asks = listOf(Triple("Chrome", cat, "what kind of animal is this") to "picture", Triple("Chrome", cat, "what colour is it") to "picture", Triple("YouTube", video, "what is he wearing") to "picture", Triple("YouTube", video, "what is he eating right now") to "picture", Triple("YouTube", video, "where is this place") to "picture", Triple("YouTube", video, "how many views does it have") to "2.9", Triple("YouTube", video, "who made this video") to "Nick",
            Triple("YouTube", video, "what is the capital of france") to "Paris", Triple("Amazon", shop, "when will it come") to "26", Triple("Amazon", shop, "is it in stock") to "stock", Triple("Amazon", shop, "where is my last order") to "elsewhere", Triple("Amazon", shop, "how do these shoes look") to "picture")
        val pool = Executors.newFixedThreadPool(4); val b = Trial.brain
        for (model in a[0].split(',')) { val got = asks.map { (q, want) -> pool.submit<Triple<String, String, Trial.Got>> { Triple(q.third, want, Trial.ask(model, b.here(q.third, q.first, q.second, sees = true), 700, Think.NONE)) } }.map { it.get() }
            for ((q, w, g) in got) println("${if (g.text.contains(w, true)) "ok  " else "MISS"} $q  ${g.ms} ms: ${(g.error ?: g.text).replace('\n', ' ').take(170)}"); println("$model: ${got.count { it.third.text.contains(it.second, true) }} of ${got.size}, median ${got.map { it.third.ms }.sorted()[got.size / 2]} ms") }
        pool.shutdown()
    }
}
