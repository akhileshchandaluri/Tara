package dev.tara.engine

import java.io.File

/** Prints how each phrase in a file is read. Run by hand while adding phrasings. */
object Explore {
    @JvmStatic fun main(args: Array<String>) {
        val out = File(args[1]).printWriter()
        File(args[0]).readLines().forEach { line ->
            if (line.isBlank() || line.startsWith("#")) { out.println(line); return@forEach }
            out.println("$line => ${show(Phone.reader.read(line))}")
        }
        out.close()
    }

    fun show(r: Reading): String = when {
        r.declined -> "DECLINED"
        else -> listOfNotNull(r.acts.takeIf { it.isNotEmpty() }?.joinToString(" ; "), r.gap?.let { "ASKS ${it.ask}" }, if (r.sure) null else "(corrected)").joinToString(" ")
    }
}
