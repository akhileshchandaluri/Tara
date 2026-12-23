package dev.tara.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireTest {
    @Test fun buildsARequestTheServiceAccepts() {
        val o = Json.parseToJsonElement(Wire.body(Wire.QUICK, listOf(Line("system", "Be \"brief\"\n"), Line("user", "ನಮಸ್ಕಾರ")), 400)).jsonObject
        assertEquals("auto/chat:free", o["model"]!!.jsonPrimitive.content)
        assertEquals("Be \"brief\"\n", o["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("ನಮಸ್ಕಾರ", o["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("400", o["max_tokens"]!!.jsonPrimitive.content)
        // The service refuses requests that carry both kinds of limit.
        assertTrue("max_completion_tokens" !in o)
        assertTrue("reasoning_effort" !in Json.parseToJsonElement(Wire.body("m", listOf(Line("user", "x")), 5, think = null)).jsonObject)
        val see = Json.parseToJsonElement(Wire.body("m", listOf(Line("user", "x", "data:image/jpeg;base64,AA")), 5)).jsonObject["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("image_url", see[1].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun readsAStreamPieceByPiece() {
        assertEquals(Piece.Text("Hel"), Wire.piece("""data: {"choices":[{"index":0,"delta":{"role":"assistant","content":"Hel"}}]}"""))
        assertEquals(Piece.Text("lo"), Wire.piece("""data:{"choices":[{"delta":{"content":[{"type":"text","text":"lo"}]}}]}"""))
        assertEquals(Piece.Thinking, Wire.piece("""data: {"choices":[{"delta":{"content":"","reasoning":"hmm"}}]}"""))
        assertEquals(Piece.Thinking, Wire.piece("""data: {"choices":[{"delta":{"content":null,"reasoning_content":"hmm"}}]}"""))
        assertEquals(Piece.End(false), Wire.piece("data: [DONE]"))
        assertEquals(Piece.End(true), Wire.piece("""data: {"choices":[{"delta":{},"finish_reason":"length"}]}"""))
        for (s in listOf("", ": keep-alive", "event: ping", "data: ", "data: {broken", """data: {"choices":[],"usage":{"total_tokens":9}}""")) assertEquals(s, Piece.Nothing, Wire.piece(s))
        assertEquals(Piece.End(false), Wire.piece("""data: {"choices":[{"delta":{},"finish_reason":"stop"}],"error":null}"""))
        assertEquals(Snag.DOWN, (Wire.piece("""data: {"error":{"code":"upstream_error","message":"gone"}}""") as Piece.Broken).trouble.snag)
    }

    @Test fun sortsErrorsByWhatToDoNext() {
        fun s(code: Int, body: String = "", after: String? = null) = Wire.trouble(code, body, after)
        fun e(code: String, message: String = "x") = """{"error":{"code":"$code","message":"$message"}}"""
        assertEquals(Snag.KEY, s(401, e("unauthenticated")).snag)
        assertEquals(Snag.BLOCKED, s(403, e("model_access_denied")).snag)
        assertEquals(Trouble(Snag.BUSY, 7), s(429, e("task_limit"), "7"))
        assertEquals(Snag.BUSY, s(502, e("models_on_cooldown")).snag)
        assertEquals(Snag.DOWN, s(502, e("no_free_candidates")).snag)
        assertEquals(Snag.DOWN, s(503, "<html>oops</html>").snag)
        assertEquals(Snag.SLOW, s(504, e("upstream_timeout")).snag)
        assertEquals(Snag.LONG, s(400, e("context_length_exceeded")).snag)
        assertEquals(Snag.LONG, s(413).snag)
        assertEquals(Snag.BLIND, s(400, e("image_input_unsupported")).snag)
        assertEquals("reasoning_effort", s(400, """{"error":{"code":"unsupported_parameter","message":"no","param":"reasoning_effort"}}""").param)
        assertEquals(Snag.EXTRA, s(400, e("invalid_request_error", "reasoning_effort is not supported")).snag)
        assertEquals(Snag.GONE, s(400, e("model_not_free")).snag)
        assertEquals(Snag.GONE, s(404).snag)
        assertTrue(s(429).again); assertTrue(!s(401).again); assertTrue(!s(403).again)
        // A minute is the longest anyone should be asked to wait.
        assertEquals(60, s(429, "", "86400").wait)
    }

    @Test fun understandsWhateverAddressIsPasted() {
        assertEquals(Wire.FREEAI, Wire.base("https://www.freeai.com/api/v1/"))
        assertEquals(Wire.FREEAI, Wire.base("https://www.freeai.com/api/v1/chat/completions"))
        assertEquals("https://api.groq.com/openai/v1", Wire.base("api.groq.com/openai/v1"))
        assertEquals("http://192.168.1.5:11434/v1", Wire.base("192.168.1.5:11434/v1"))
        assertEquals("http://localhost:1234/v1", Wire.base("http://localhost:1234/v1"))
        // A key must never travel in the open across the internet.
        assertNull(Wire.base("http://api.example.com/v1"))
        assertNull(Wire.base("")); assertNull(Wire.base("not a url")); assertNull(Wire.base("ftp://x.com"))
    }

    @Test fun listsModels() {
        val l = Wire.offers("""{"object":"list","data":[{"id":"auto/chat:free","name":"Auto chat","context_length":128000,"capabilities":{"streaming":true,"vision":false}},{"id":"b:free","capabilities":{"vision":true,"reasoning":true}},{"nope":1}]}""")
        assertEquals(listOf("auto/chat:free", "b:free"), l.map { it.id })
        assertEquals(false, l[0].sight); assertEquals(true, l[1].sight); assertNull(l[0].thinks)
        assertTrue(Wire.offers("<html>").isEmpty())
        assertEquals("hi", Wire.whole("""{"choices":[{"message":{"content":"hi"}}]}"""))
        assertNull(Wire.whole("nonsense"))
    }

    /** One of the free models turns down every request that contains its own earlier words. */
    @Test fun tellsAConversationInOneMessageWhereAModelNeedsThat() {
        val all = listOf(Line("system", "S"), Line("user", "end the meeting"), Line("assistant", "ask: Which one?"), Line("user", "the Zoom one"))
        val f = Wire.flat(all)
        assertEquals(listOf("system", "user"), f.map { it.role })
        assertEquals("Earlier in this conversation:\nThey said: end the meeting\nYou said: ask: Which one?\n\nNow:\nthe Zoom one", f[1].text)
        assertEquals(all.take(2), Wire.flat(all.take(2)))
        assertEquals("data:x", Wire.flat(listOf(Line("user", "look", "data:x"), Line("assistant", "a"), Line("user", "b"))).single().image)
        assertEquals(Snag.ODD, Wire.trouble(400, """{"error":{"code":"request_rejected","message":"The model rejected this request."}}""").snag)
    }
}
