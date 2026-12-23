package dev.tara.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Everything that can go wrong on the way to a model, sorted by what should happen next. */
enum class Snag {
    /** The key is wrong or was revoked. Only the owner can fix that. */
    KEY,
    /** The service refuses this account or request. Trying again would only annoy it. */
    BLOCKED,
    /** Too much at once. Worth waiting for. */
    BUSY,
    /** The request is too long for the model. */
    LONG,
    /** This model can't look at pictures. */
    BLIND,
    /** The service doesn't know one of the optional settings. The same request without it will work. */
    EXTRA,
    /** The model isn't there any more. */
    GONE,
    /** Trouble on their side. Another model or another try may work. */
    DOWN,
    /** This model doesn't take the request the way it was put. */
    ODD,
    /** Another model than the one that was asked took over. */
    OTHER,
    /** No answer in time. */
    SLOW,
    /** The phone has no connection. */
    OFFLINE,
    /** An answer came back with nothing in it. */
    EMPTY,
}

data class Trouble(val snag: Snag, /** Seconds the service asked to wait. */ val wait: Int = 0, val param: String? = null) { val again get() = snag == Snag.BUSY || snag == Snag.OTHER || snag == Snag.DOWN || snag == Snag.ODD || snag == Snag.SLOW || snag == Snag.EMPTY }

/** One event of an answer that arrives piece by piece. */
sealed interface Piece {
    data class Text(val text: String) : Piece
    /** The model is thinking to itself. Shown as activity, never as words. */
    data object Thinking : Piece
    data class Broken(val trouble: Trouble) : Piece
    data class End(val cut: Boolean) : Piece
    data object Nothing : Piece
}

/** How long a model may think to itself before it answers. Most free models do, and it is most of the waiting. */
enum class Think { /** Answer at once. */ NONE, /** Work it out first, for the hard ones. */ SOME }

/** A model the service offers. A capability the service doesn't mention is unknown, not missing. */
data class Offer(val id: String, val name: String, val context: Int?, val sight: Boolean?, val thinks: Boolean?, val free: Boolean? = null)

/** The chat format FreeAI speaks, which most other services speak too. Pure text in, pure text out, so all of it is tested without a network. */
object Wire {
    const val FREEAI = "https://www.freeai.com/api/v1"
    const val QUICK = "auto/chat:free"
    /** Slower to start than [QUICK], and far better at telling what a screen means: 35 of 38 sensible steps against 11 of 19. */
    const val STEADY = "cheaperinference/beam-contributor"
    const val CLEVER = "auto/reasoning:free"
    const val CAREFUL = "auto/coding:free"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Accepts what people paste: with or without a slash, "/v1" or the full path. */
    fun base(typed: String): String? {
        var s = typed.trim().trimEnd('/')
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        if (!s.contains("://")) s = (if (Regex("""^(localhost|10\.|127\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)""").containsMatchIn(s)) "http://" else "https://") + s
        s = s.removeSuffix("/chat/completions").removeSuffix("/models").trimEnd('/')
        val host = s.substringAfter("://").substringBefore('/')
        if (host.isEmpty() || !(s.startsWith("https://") || s.startsWith("http://"))) return null
        // Plain http would show the key to anyone on the way, so it is only for a computer on the same network.
        if (s.startsWith("http://") && !Regex("""^(localhost|10\.|127\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|[\w-]+(\.local)?(:|$))""").containsMatchIn(host)) return null
        return s
    }

    /**
     * A whole conversation as one message. Some models turn down requests that contain what they said before, unless their
     * thinking comes along with it, and that is never kept.
     */
    fun flat(lines: List<Line>): List<Line> {
        val top = lines.takeWhile { it.role == "system" }; val talk = lines.drop(top.size)
        if (talk.none { it.role == "assistant" }) return lines
        val last = talk.last(); val before = talk.dropLast(1).joinToString("\n") { (if (it.role == "assistant") "You said: " else "They said: ") + it.text }
        return top + Line("user", "Earlier in this conversation:\n$before\n\nNow:\n${last.text}", last.image ?: talk.lastOrNull { it.image != null }?.image)
    }

    fun body(model: String, lines: List<Line>, most: Int, stream: Boolean = true, heat: Double? = 0.2, think: Think? = Think.NONE): String = buildJsonObject {
        put("model", model)
        putJsonArray("messages") {
            for (l in lines) addJsonObject {
                put("role", l.role)
                val image = l.image
                if (image == null) put("content", l.text) else putJsonArray("content") {
                    addJsonObject { put("type", "text"); put("text", l.text) }
                    addJsonObject { put("type", "image_url"); putJsonObject("image_url") { put("url", image) } }
                }
            }
        }
        put("max_tokens", most)
        put("stream", stream)
        if (heat != null) put("temperature", heat)
        // Services that don't know this setting say so, and it is left out from then on.
        if (think != null) put("reasoning_effort", if (think == Think.NONE) "none" else "low")
    }.toString()

    private val named = Regex("\"model\"\\s*:\\s*\"([^\"]{2,80})\"")
    /**
     * Whether this answer comes from another model than the one that was asked. After ten seconds without a free place
     * FreeAI hands a question to a much weaker one, and says so only here.
     */
    fun other(line: String, asked: String): Boolean {
        if (!line.startsWith("data:") || asked.startsWith("auto/")) return false
        val by = named.find(line.take(1500))?.groupValues?.get(1)?.substringAfterLast('/')?.lowercase() ?: return false; val want = asked.substringAfterLast('/').lowercase()
        return by != want && !by.startsWith(want) && !want.startsWith(by)
    }

    /** Reads one line of a streamed answer. */
    fun piece(line: String): Piece {
        if (!line.startsWith("data:")) return Piece.Nothing
        val data = line.substring(5).trim()
        if (data == "[DONE]") return Piece.End(false)
        val o = parse(data) as? JsonObject ?: return Piece.Nothing
        o["error"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let { return Piece.Broken(trouble(null, o)) }
        val c = (o["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return Piece.Nothing
        val d = (c["delta"] ?: c["message"]) as? JsonObject
        val text = d?.get("content")?.words()
        if (!text.isNullOrEmpty()) return Piece.Text(text)
        // Nothing worth waiting for comes after this, only a count of words.
        c["finish_reason"]?.word()?.let { if (it == "length") return Piece.End(true) else if (it == "stop") return Piece.End(false) }
        if (listOf("reasoning", "reasoning_content", "thinking").any { d?.get(it)?.words()?.isNotEmpty() == true }) return Piece.Thinking
        return Piece.Nothing
    }

    /** Reads an answer that arrived whole. */
    fun whole(body: String): String? = ((((parse(body) as? JsonObject)?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject)?.get("content")?.words()

    fun offers(body: String): List<Offer> {
        val root = parse(body)
        val list = root as? JsonArray ?: (root as? JsonObject)?.let { (it["data"] ?: it["models"]) as? JsonArray } ?: return emptyList()
        return list.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.word() ?: o["name"]?.word() ?: return@mapNotNull null
            val can = o["capabilities"] as? JsonObject
            val sees = can?.get("vision")?.yes() ?: ((o["architecture"] as? JsonObject)?.get("input_modalities") as? JsonArray)?.any { it.word() == "image" }
            Offer(id, o["name"]?.word() ?: id, (o["context_length"] as? JsonPrimitive)?.intOrNull, sees, can?.get("reasoning")?.yes(), o["free"]?.yes())
        }
    }

    /** Sorts an error by what to do about it. The service's own code counts first, the number after it. */
    fun trouble(status: Int, body: String, retryAfter: String? = null): Trouble = trouble(status, parse(body) as? JsonObject, retryAfter?.trim()?.toIntOrNull() ?: 0)

    private fun trouble(status: Int?, o: JsonObject?, wait: Int = 0): Trouble {
        val e = o?.get("error")
        val x = e as? JsonObject
        val code = (x?.get("code")?.word() ?: x?.get("type")?.word()).orEmpty().lowercase()
        val said = (x?.get("message")?.word() ?: e?.word() ?: o?.get("message")?.word()).orEmpty().lowercase()
        val param = x?.get("param")?.word()
        val number = status ?: code.toIntOrNull()
        val snag = when {
            code in setOf("unauthenticated", "invalid_api_key") || number == 401 -> Snag.KEY
            code == "image_input_unsupported" -> Snag.BLIND
            code in setOf("context_length_exceeded", "output_limit_exceeded", "request_too_large") || number == 413 -> Snag.LONG
            code in setOf("unsupported_parameter", "invalid_parameter") || number == 400 && ("reasoning" in said || "unsupported" in said || "temperature" in said) -> Snag.EXTRA
            code in setOf("model_not_free", "model_not_found") -> Snag.GONE
            code == "request_rejected" -> Snag.ODD
            code in setOf("task_limit", "models_on_cooldown", "rate_limit_exceeded") || number == 429 -> Snag.BUSY
            code == "model_access_denied" || number == 403 -> Snag.BLOCKED
            code in setOf("upstream_timeout", "time_limit") || number == 504 || number == 408 -> Snag.SLOW
            number == 404 -> Snag.GONE
            number == 400 && ("image" in said) -> Snag.BLIND
            number == 400 && ("too long" in said || "context" in said || "tokens" in said) -> Snag.LONG
            else -> Snag.DOWN
        }
        return Trouble(snag, wait.coerceIn(0, 60), param)
    }

    private fun parse(s: String): JsonElement? = try { json.parseToJsonElement(s) } catch (_: Exception) { null }
    private fun JsonElement.word(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.yes(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull
    /** Content is usually a string, and sometimes a list of parts. */
    private fun JsonElement.words(): String? = when (this) {
        is JsonPrimitive -> contentOrNull
        is JsonArray -> mapNotNull { (it as? JsonObject)?.get("text")?.word() }.joinToString("")
        else -> null
    }
}
