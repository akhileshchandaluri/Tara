package dev.tara.app.data

import dev.tara.app.BuildConfig

/**
 * Who makes Tara and where she lives. If you build your own version, change these lines and REPO in
 * app/build.gradle.kts, and keep the NOTICE file: it says where the original comes from.
 */
object Maker {
    const val NAME = dev.tara.engine.MAKER
    const val INTRO = "I make Tara, and she’s free and open for everyone. Tell me what she should learn next."
    const val GITHUB = "https://github.com/akhileshchandaluri"
    /** Shown as soon as there is a link. */
    const val LINKEDIN = ""

    /** The project's own page. */
    const val HOME = "https://github.com/" + BuildConfig.REPO
    const val DOWNLOAD = "$HOME/releases/latest"
    const val LICENCE = "$HOME/blob/main/LICENSE"
    /** The small file that tells every phone which version is the newest and where feedback goes. */
    const val NEWS = "https://raw.githubusercontent.com/" + BuildConfig.REPO + "/main/news.json"
    /** Updates are taken from here and from nowhere else. */
    const val FILES = "$HOME/releases/download/"

    /** Tiny files whose downloads GitHub counts: one that every phone fetches once, and one for every month. That is how many phones use her, and nothing else. */
    const val COUNT = "$HOME/releases/download/count/"

    const val FREEAI_PRIVACY = "https://www.freeai.com/privacy"
}
