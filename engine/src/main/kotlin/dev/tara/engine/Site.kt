package dev.tara.engine

import kotlinx.serialization.Serializable

/** Places a search can go. Each opens a normal web link, which Android hands to the matching app if it is installed. */
@Serializable
enum class Site(val label: String, private val url: String, vararg val names: String, val plays: Boolean = false) {
    WEB("Google", "https://www.google.com/search?q=%s", "google", "web", "internet", "online", "net", "chrome", "browser"),
    IMAGES("Google Images", "https://www.google.com/search?udm=2&q=%s", "images", "google images", "pictures"),
    NEWS("Google News", "https://news.google.com/search?q=%s", "news", "google news"),
    SHOPPING("Google Shopping", "https://www.google.com/search?udm=28&q=%s", "shopping", "google shopping"),
    YOUTUBE("YouTube", "https://www.youtube.com/results?search_query=%s", "youtube", "yt", "you tube", "utube", plays = true),
    YT_MUSIC("YouTube Music", "https://music.youtube.com/search?q=%s", "youtube music", "yt music", plays = true),
    SPOTIFY("Spotify", "https://open.spotify.com/search/%s", "spotify", plays = true),
    MAPS("Maps", "https://www.google.com/maps/search/?api=1&query=%s", "maps", "google maps", "map"),
    PLAY_STORE("Play Store", "https://play.google.com/store/search?c=apps&q=%s", "play store", "playstore", "google play", "app store"),
    WIKIPEDIA("Wikipedia", "https://en.wikipedia.org/w/index.php?search=%s", "wikipedia", "wiki"),
    AMAZON("Amazon", "https://www.amazon.in/s?k=%s", "amazon"),
    FLIPKART("Flipkart", "https://www.flipkart.com/search?q=%s", "flipkart"),
    MYNTRA("Myntra", "https://www.myntra.com/%s", "myntra"),
    SWIGGY("Swiggy", "https://www.swiggy.com/search?query=%s", "swiggy"),
    ZOMATO("Zomato", "https://www.zomato.com/search?q=%s", "zomato"),
    REDDIT("Reddit", "https://www.reddit.com/search/?q=%s", "reddit"),
    GITHUB("GitHub", "https://github.com/search?q=%s", "github", "git hub"),
    STACK("Stack Overflow", "https://stackoverflow.com/search?q=%s", "stack overflow", "stackoverflow"),
    X("X", "https://x.com/search?q=%s", "twitter"),
    INSTAGRAM("Instagram", "https://www.instagram.com/explore/search/keyword/?q=%s", "instagram", "insta"),
    PINTEREST("Pinterest", "https://www.pinterest.com/search/pins/?q=%s", "pinterest"),
    LINKEDIN("LinkedIn", "https://www.linkedin.com/search/results/all/?keywords=%s", "linkedin", "linked in");

    fun link(query: String): String {
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        // Path-style links need %20. A plus sign there is a literal plus.
        return url.replace("%s", if (url.contains('?')) q else q.replace("+", "%20"))
    }

    companion object {
        /** Longest names first, so "youtube music" is not read as YouTube. */
        val byName: List<Pair<List<String>, Site>> = entries
            .flatMap { site -> site.names.map { it.split(' ') to site } }
            .sortedByDescending { it.first.size }
    }
}
