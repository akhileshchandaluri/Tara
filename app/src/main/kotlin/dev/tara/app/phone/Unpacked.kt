package dev.tara.app.phone

import android.content.Context
import dev.tara.app.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Her models travel packed inside the app, which saves some 17 MB in every download. The first time one is needed it is
 * unpacked into the cache, and from then on it is read from there. If Android clears the cache, it is simply unpacked again.
 */
object Unpacked {
    @Synchronized fun model(context: Context, name: String): MappedByteBuffer {
        val dir = File(context.cacheDir, "models").apply { mkdirs() }; val file = File(dir, "${BuildConfig.VERSION_CODE}-$name")
        if (!file.exists()) {
            dir.listFiles()?.forEach { if (it.name.substringAfter('-').removeSuffix(".part") == name) it.delete() }
            val part = File(dir, file.name + ".part"); context.assets.open(name).use { i -> part.outputStream().use { o -> i.copyTo(o, 1 shl 17) } }
            check(part.renameTo(file)) { "There is no room for $name" }
        }
        // Mapped, not read: only what is needed takes up memory.
        return FileInputStream(file).channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }
    }
}
