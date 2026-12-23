package dev.tara.engine

/**
 * Pages inside the apps people use every day that Android can open directly. "Open my YouTube history" or "insta reels" then
 * takes no way through menus. Each is an ordinary web address that belongs to the app.
 */
object Inside {
    class Door(val app: String, val names: String, val pages: List<Pair<Regex, String>>)
    private fun door(app: String, names: String, vararg pages: Pair<String, String>) = Door(app, names, pages.map { Regex("^(?:${it.first})$") to it.second })

    private val doors = listOf(
        door("com.instagram.android", "instagram|insta|ig", "reels?" to "https://www.instagram.com/reels/", "messages|dms?|direct messages|inbox|chats?" to "https://www.instagram.com/direct/inbox/", "explore|explore page" to "https://www.instagram.com/explore/"),
        door("com.google.android.youtube", "youtube|yt", "shorts?" to "https://www.youtube.com/shorts", "subscriptions?|subs" to "https://www.youtube.com/feed/subscriptions", "history|watch history" to "https://www.youtube.com/feed/history", "liked videos|likes" to "https://www.youtube.com/playlist?list=LL", "watch later(?: list)?" to "https://www.youtube.com/playlist?list=WL"),
        door("in.amazon.mShop.android.shopping", "amazon", "orders?|order history|packages?" to "https://www.amazon.in/gp/css/order-history", "cart|basket" to "https://www.amazon.in/gp/cart/view.html", "wish ?list" to "https://www.amazon.in/hz/wishlist/ls"),
        door("com.flipkart.android", "flipkart", "orders?|order history" to "https://www.flipkart.com/account/orders", "cart|basket" to "https://www.flipkart.com/viewcart", "wish ?list" to "https://www.flipkart.com/wishlist"),
        door("com.spotify.music", "spotify", "liked songs|likes|favou?rites" to "https://open.spotify.com/collection/tracks"),
        door("com.linkedin.android", "linkedin", "messages|inbox|chats?" to "https://www.linkedin.com/messaging/", "jobs?" to "https://www.linkedin.com/jobs/", "network|connections" to "https://www.linkedin.com/mynetwork/", "notifications?" to "https://www.linkedin.com/notifications/"),
        door("com.twitter.android", "twitter|x", "messages|dms?|inbox" to "https://x.com/messages", "notifications?" to "https://x.com/notifications", "bookmarks?" to "https://x.com/i/bookmarks"),
    )
    /** Places so well known that nobody has to say which app they are in. */
    private val alone = mapOf("reels" to "com.instagram.android", "insta reels" to "com.instagram.android", "youtube shorts" to "com.google.android.youtube", "shorts" to "com.google.android.youtube")

    private val lead = "(?:(?:please|pls|now|then|okay|ok|just|hey|arre|can you|could you|i want to|let me|lets) )*"
    private val open = "(?:open|go to|show me|show|check|take me to|see|launch|start)"
    private val tail = "(?: (?:page|tab|section|please|yaar|bro|na|kholo|dikhao|now|app))*"

    /** The app one of these addresses belongs to. */
    fun owner(url: String): String? = doors.firstOrNull { d -> d.pages.any { it.second == url } }?.app

    /** The address of the page [text] asks for. [has] tells which apps there are, and [front] which one is open. */
    fun find(text: String, has: (String) -> Boolean, front: String? = null): String? {
        val t = Regex("^$lead").replace(Names.plain(text), ""); if (t.split(' ').size > 9) return null
        for (d in doors) {
            if (!has(d.app)) continue
            val page = listOf("^$open (?:my |the )?(?:${d.names}) (?:and |then |app |to )*(?:$open )?(?:my |the )?(.+?)$tail$", "^$open (?:my |the )?(.+?) (?:in|on|of|from|inside|par|pe|mein) (?:my |the )?(?:${d.names})$tail$", "^(?:my |the )?(?:${d.names}) (.+?)$tail$")
                .firstNotNullOfOrNull { Regex(it).find(t)?.groupValues?.get(1) } ?: Regex("^$open (?:my |the )?(.+?)$tail$").find(t)?.groupValues?.get(1)?.takeIf { d.app == front || alone[it] == d.app } ?: continue
            d.pages.firstOrNull { it.first.matches(page) }?.let { return it.second }
        }
        return null
    }
}
