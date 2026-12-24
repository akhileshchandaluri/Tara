package dev.tara.app.data

import kotlinx.serialization.Serializable

/** What the project's page says about the newest Tara. The file is news.json at the top of the repository. */
@Serializable
data class News(
    val code: Int = 0,
    val name: String = "",
    val apk: String = "",
    val size: Long = 0,
    /** The fingerprint of the file. Anything else that arrives is thrown away. */
    val sha256: String = "",
    /** The fingerprint of the certificate it is signed with. Whoever built their own Tara isn't offered this one. */
    val signer: String = "",
    val minSdk: Int = 28,
    val notes: List<String> = emptyList(),
    val form: Form? = null,
)

/** The form that takes feedback, and which of its questions takes what. */
@Serializable
data class Form(val url: String = "", val kind: String = "", val text: String = "", val reply: String = "", val phone: String = "")

/** What this phone remembers about new versions. */
@Serializable
data class Fresh(
    val news: News? = null,
    val looked: Long = 0,
    /** The newest version a notification was shown for. */
    val told: Int = 0,
    /** Set while Android replaces her: the version she was, when it began, and whether she was open. */
    val from: Int = 0,
    val began: Long = 0,
    val open: Boolean = false,
    /** A new version is in place and hasn't been shown yet. */
    val arrived: Boolean = false,
    /** This phone was counted once, and in which month it was counted last. See [Maker.COUNT]. */
    val counted: Boolean = false, val month: String = ""
)

/** One piece of feedback. It stays on the phone until it has really been sent. */
@Serializable
data class Letter(val id: Long, val kind: String, val text: String, val reply: String = "", val phone: String = "", val sent: Long = 0)
