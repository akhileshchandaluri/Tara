package dev.tara.app.phone

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.Build
import android.util.Log
import dev.tara.engine.Bands
import kotlin.math.log10

/**
 * What the phone's own speaker is playing at this moment, as loudness in a few strips and nothing more. Android offers this
 * to anything that draws music as moving bars. Tara uses it to know a video's voice from the one of her owner.
 */
class Playing(private val audio: AudioManager) {
    private var bars: Visualizer? = null
    private var coarse: Bands? = null
    private var fine: Bands? = null
    /** The last look: a few strips to notice a voice by, and many to take the sound out with. */
    var few = DoubleArray(Bands.COUNT) { -120.0 }; private set
    var many = DoubleArray(Bands.MANY.size - 1) { -120.0 }; private set
    private val wave = ByteArray(1024)
    private val level = Visualizer.MeasurementPeakRms()
    private var scaled = false; private var tick = 0
    val on get() = bars != null
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()

    /** Whether something is coming out of the phone's own speaker, and not out of headphones or another box. */
    fun aloud(): Boolean {
        if (!audio.isMusicActive) return false
        if (Build.VERSION.SDK_INT >= 33) return audio.getAudioDevicesForAttributes(media).any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || it.type == 24 }
        return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.type in setOf(3, 4, 7, 8, 11, 22, 23, 26, 27, 30) }
    }

    fun open(): Boolean {
        if (bars != null) return true
        return try {
            bars = Visualizer(0).apply { captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(wave.size); measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS; scalingMode = Visualizer.SCALING_MODE_AS_PLAYED; enabled = true }
            scaled = false; coarse = Bands(bars!!.samplingRate / 1000, bars!!.captureSize); fine = Bands(bars!!.samplingRate / 1000, bars!!.captureSize, Bands.MANY); true
        } catch (e: Throwable) { Log.i("Tara", "This phone doesn't tell what it is playing: $e"); close(); false }
    }

    fun close() { bars?.runCatching { enabled = false; release() }; bars = null }

    /** Takes a look at what is playing right now. */
    fun look() {
        few.fill(-120.0); many.fill(-120.0); val b = bars ?: return
        try {
            if (b.getWaveForm(wave) != Visualizer.SUCCESS) return
            if (scaled || ++tick % 25 == 0) b.getMeasurementPeakRms(level)
            // Played softly, the plain numbers are too coarse to be of use. Then the shape comes from one and the loudness from the other.
            if (tick % 25 == 0 && scaled != (level.mRms < (if (scaled) -3400 else -3900)) && level.mRms > -9000) { scaled = !scaled; b.enabled = false; b.scalingMode = if (scaled) Visualizer.SCALING_MODE_NORMALIZED else Visualizer.SCALING_MODE_AS_PLAYED; b.enabled = true; return }
            if (scaled) tick++
            few = coarse!!.of { ((wave[it].toInt() and 255) - 128) / 128.0 }; many = fine!!.of { ((wave[it].toInt() and 255) - 128) / 128.0 }
            if (scaled) { var all = 0.0; for (i in 0 until b.captureSize) { val v = ((wave[i].toInt() and 255) - 128) / 128.0; all += v * v }; val lift = level.mRms / 100.0 - 10 * log10(maxOf(1e-9, all / b.captureSize)); for (i in few.indices) few[i] += lift; for (i in many.indices) many[i] += lift }
        } catch (e: Throwable) { /* one piece without it does no harm */ }
    }
}
