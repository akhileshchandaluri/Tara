package dev.tara.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tara.engine.Act
import dev.tara.engine.ClockOp
import dev.tara.engine.Domain
import dev.tara.engine.Fact
import dev.tara.engine.Key
import dev.tara.engine.MediaOp
import dev.tara.engine.Radio
import dev.tara.engine.RingMode
import dev.tara.engine.SelfOp
import dev.tara.engine.Switch
import dev.tara.engine.domain

/** Tara's own line icons, drawn on a 24 unit grid with one round pen. */
enum class Glyph(private val d: String) {
    MIC("M12 3a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3"), UP("M12 20V5M5.5 11.5L12 5l6.5 6.5"), STOP("M7 7h10v10H7z"), CLOSE("M6 6l12 12M18 6L6 18"),
    UNDO("M8.5 5L4 9.5L8.5 14M4 9.5h10.5a5 5 0 0 1 0 10H11"), CHECK("M4.5 12.5l5 5l10 -11"), CARE("M12 4L21 19.5H3zM12 10v4.5M12 17v.01"), PLAY("M8 5.5v13l11 -6.5z"), PAUSE("M9 5.5v13M15 5.5v13"), NEXT("M6 6v12l9 -6zM18 6v12"), PREVIOUS("M18 6v12l-9 -6zM6 6v12"),
    PLUS("M12 5v14M5 12h14"), DOWNLOAD("M12 4v11M7 10.5l5 5l5 -5M5 19.5h14"), MINUS("M5 12h14"), TIMER("M12 7.5a6.75 6.75 0 1 0 0 13.5a6.75 6.75 0 0 0 0 -13.5zM12 11v3.5l2.5 1.5M9.5 3h5"), ALARM("M12 6a7.5 7.5 0 1 0 0 15a7.5 7.5 0 0 0 0 -15zM12 9.5V14l3 1.5M3.5 6.5L6.5 4M20.5 6.5L17.5 4"),
    BELL("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 21h4"), CALENDAR("M5 6h14v14H5zM5 10.5h14M9 3.5V7M15 3.5V7"), TORCH("M8 3h8v3.5L14 10v10.5h-4V10L8 6.5zM8 6.5h8M12 13v2.5"),
    SUN("M12 8a4 4 0 1 0 0 8a4 4 0 0 0 0 -8zM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4 -1.4M17.3 6.7l1.4 -1.4"), VOLUME("M4 9.5v5h3.5L12 19V5L7.5 9.5zM15.5 9a4 4 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11"),
    MUTE("M4 9.5v5h3.5L12 19V5L7.5 9.5zM16 9.5l5 5M21 9.5l-5 5"), MOON("M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10z"), VIBRATE("M8.5 4h7v16h-7zM5 8v8M19 8v8M2.5 10v4M21.5 10v4"),
    MUSIC("M9 18V6l10 -2v12M9 18a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 0 1 5 0zM19 16a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 0 1 5 0z"), CALL("M6 4h3.5l1.5 4.5l-2 1.5a11 11 0 0 0 5 5l1.5 -2L20 14.5V18a2 2 0 0 1 -2 2A14 14 0 0 1 4 6a2 2 0 0 1 2 -2z"),
    MESSAGE("M4 5.5h16v11H11l-4.5 3.5v-3.5H4z"), MAIL("M3.5 6h17v12.5h-17zM3.5 7l8.5 6.5L20.5 7"), PIN("M12 21s-6.5 -6 -6.5 -11a6.5 6.5 0 0 1 13 0c0 5 -6.5 11 -6.5 11zM12 7.7a2.3 2.3 0 1 0 0 4.6a2.3 2.3 0 0 0 0 -4.6z"),
    ROUTE("M6 20.5a2 2 0 1 0 0 -4a2 2 0 0 0 0 4zM18 7.5a2 2 0 1 0 0 -4a2 2 0 0 0 0 4zM8 18.5h7a3.25 3.25 0 0 0 0 -6.5H9a3.25 3.25 0 0 1 0 -6.5h7"), CLOUD("M7 18.5a4.5 4.5 0 0 1 -.4 -9A6 6 0 0 1 18 10.5a4 4 0 0 1 -.5 8z"),
    APPS("M5 5h5v5H5zM14 5h5v5h-5zM5 14h5v5H5zM14 14h5v5h-5z"), SEARCH("M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 0 0 0 -13zM15.5 15.5L20.5 20.5"), SLIDERS("M4 7h9M17 7h3M4 17h3M11 17h9M15 5v4M9 15v4"),
    WIFI("M3 9a13 13 0 0 1 18 0M6.3 12.7a8.2 8.2 0 0 1 11.4 0M9.5 16.3a3.6 3.6 0 0 1 5 0M12 19.5v.01"), BLUETOOTH("M7 7.5l10 9L12 21V3l5 4.5l-10 9"),
    PLANE("M12 2.5c1 0 1.5 1 1.5 2.5v4l7 4.5v2l-7 -2v4l2 1.5v1.5l-3.5 -1l-3.5 1V19l2 -1.5v-4l-7 2v-2L10.5 9V5c0 -1.5 .5 -2.5 1.5 -2.5z"), CAMERA("M4 7.5h3.5L9 5h6l1.5 2.5H20v12H4zM12 10a3.3 3.3 0 1 0 0 6.6a3.3 3.3 0 0 0 0 -6.6z"),
    LOCK("M6 11h12v9.5H6zM8.5 11V7.5a3.5 3.5 0 0 1 7 0V11"), HOME("M4 11l8 -7l8 7v9h-5.5v-5.5h-5V20H4z"), BACK("M15 5l-7 7l7 7"), FORWARD("M9 5l7 7l-7 7"),
    TAP("M9 13.5V5.7a1.7 1.7 0 0 1 3.4 0V11M12.4 11V9.6a1.6 1.6 0 0 1 3.2 0V12M15.6 12v-.6a1.5 1.5 0 0 1 3 0V15a6 6 0 0 1 -6 6h-.8a6 6 0 0 1 -5 -2.7L4.4 14.6a1.6 1.6 0 0 1 2.7 -1.8L9 15"),
    SCROLL("M12 4v16M7.5 8.5L12 4l4.5 4.5M7.5 15.5L12 20l4.5 -4.5"), EYE("M2.5 12S6 5.5 12 5.5S21.5 12 21.5 12S18 18.5 12 18.5S2.5 12 2.5 12zM12 9.3a2.7 2.7 0 1 0 0 5.4a2.7 2.7 0 0 0 0 -5.4z"), NOTE("M6 3.5h8l4.5 4.5v12.5H6zM9 12h6M9 16h4"),
    LIST("M9 6h11M9 12h11M9 18h11M4.5 6v.01M4.5 12v.01M4.5 18v.01"), COPY("M9 9h11v11H9zM5.5 15H4V4h11v1.5"), BATTERY("M3.5 8h15v8h-15zM21.5 11v2M6.5 11v2M9.5 11v2"), EQUALS("M5 9h14M5 15h14"), DICE("M5 5h14v14H5zM9 9v.01M15 15v.01M12 12v.01"),
    BOLT("M13 2.5L5 13.5h6l-1 8l8 -11h-6z"), HEADPHONES("M4.5 15v-3a7.5 7.5 0 0 1 15 0v3M4.5 14.5h3v6h-3zM16.5 14.5h3v6h-3z"), PERSON("M12 4a4 4 0 1 0 0 8a4 4 0 0 0 0 -8zM4.5 20.5a7.5 7.5 0 0 1 15 0"),
    TRASH("M5 7h14M9 7V4.5h6V7M7 7l1 13.5h8L17 7"), PENCIL("M5 19l.8 -3.8L16 5l3 3L8.8 18.2zM13.5 7.5l3 3"), SHARE("M12 15V4M8 7.5L12 3.5l4 4M5.5 12.5v7.5h13v-7.5"), HELP("M9 9a3 3 0 1 1 4.5 2.6c-1 .6 -1.5 1.1 -1.5 2.4M12 17.5v.01"),
    KEYBOARD("M3.5 6.5h17v11h-17zM7 10v.01M10.5 10v.01M14 10v.01M17.5 10v.01M8 14h8"), GLOBE("M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 0 0 0 -17zM3.5 12h17M12 3.5c-5 5 -5 12 0 17c5 -5 5 -12 0 -17z"), SHIELD("M12 3l7.5 3v5.5c0 4.5 -3 7.5 -7.5 9.5c-4.5 -2 -7.5 -5 -7.5 -9.5V6z"),
    KEY("M8 8a4 4 0 1 0 0 8a4 4 0 0 0 0 -8zM12 12h9M17.200 12v3.200M20.600 12v2.600"), PLUG("M9 3v5M15 3v5M6.5 8h11v3.5a5.5 5.5 0 0 1 -11 0zM12 17v4.5"), ROTATE("M4.5 12a7.5 7.5 0 0 1 13 -5.2L20 9.5M20 4.5v5h-5M19.5 12a7.5 7.5 0 0 1 -13 5.2L4 14.5M4 19.5v-5h5"), PAWN("M12 4a3 3 0 1 0 0 6a3 3 0 0 0 0 -6zM8.5 10h7M10.3 10c0 3.5 -1 5 -2.8 7h9c-1.8 -2 -2.800 -3.500 -2.800 -7M6.500 17h11v3.500h-11z"), BRUSH("M20 4c-4 1.500 -8.500 5.500 -10.500 9l2.500 2.500C15.500 13.500 18.500 8.500 20 4zM9.500 13c-2.500 0 -3.800 1.500 -3.900 3.500c-.1 1.700 -.8 2.700 -2.100 3.500c3 .9 8 .4 8.500 -4.500"),
    STAR("M12 3.4L14.23 9.33L20.56 9.62L15.61 13.57L17.29 19.68L12 16.2L6.71 19.68L8.39 13.57L3.44 9.62L9.77 9.33z"),
    WAND("M4.500 19.500L14 10M15.500 3.500v4M13.500 5.500h4M19 10.500v3M17.500 12h3M9 4v2.500M7.750 5.250h2.500"), WAIT("M7 3.5h10M7 20.5h10M8 3.5c0 5 4 5.5 4 8.5s-4 3.5 -4 8.5M16 3.5c0 5 -4 5.5 -4 8.5s4 3.5 4 8.5");

    val path: Path by lazy { PathParser().parsePathString(d).toPath() }

    fun draw(scope: DrawScope, color: Color, size: Float, x: Float = 0f, y: Float = 0f, pen: Float = 2f) = scope.withTransform({ translate(x, y); scale(size / 24f, size / 24f, Offset.Zero) }) {
        drawPath(path, color, style = Stroke(pen, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun Icon(glyph: Glyph, modifier: Modifier = Modifier, color: Color = LocalPaints.current.ink, size: Dp = 24.dp, pen: Float = 2f) =
    Canvas(modifier.size(size)) { glyph.draw(this, color, this.size.width, pen = pen) }

val Domain.glyph get() = when (this) { Domain.TIME -> Glyph.TIMER; Domain.LIGHT -> Glyph.SUN; Domain.SOUND -> Glyph.VOLUME; Domain.PEOPLE -> Glyph.MESSAGE; Domain.PLACES -> Glyph.PIN; Domain.APPS -> Glyph.APPS; Domain.ANSWERS -> Glyph.EQUALS }

val Radio.glyph get() = when (this) {
    Radio.WIFI -> Glyph.WIFI; Radio.BLUETOOTH -> Glyph.BLUETOOTH; Radio.AIRPLANE -> Glyph.PLANE; Radio.LOCATION -> Glyph.PIN; Radio.BATTERY_SAVER -> Glyph.BATTERY; Radio.DARK_MODE, Radio.NIGHT_LIGHT -> Glyph.MOON
    Radio.AUTO_ROTATE -> Glyph.ROTATE; Radio.MOBILE_DATA, Radio.DATA_SAVER -> Glyph.GLOBE; Radio.HOTSPOT, Radio.NFC -> Glyph.WIFI
}

val Act.glyph: Glyph
    get() = when (this) {
        is Act.Torch -> Glyph.TORCH
        is Act.Brightness, is Act.ScreenTimeout -> Glyph.SUN
        is Act.Mute -> if (to == Switch.OFF) Glyph.VOLUME else Glyph.MUTE
        is Act.Ringer -> when (mode) { RingMode.SILENT -> Glyph.MUTE; RingMode.VIBRATE -> Glyph.VIBRATE; RingMode.NORMAL -> Glyph.BELL }
        is Act.Quiet -> Glyph.MOON
        is Act.Media -> when (op) { MediaOp.PAUSE -> Glyph.PAUSE; MediaOp.NEXT, MediaOp.FORWARD -> Glyph.NEXT; MediaOp.PREVIOUS, MediaOp.REWIND -> Glyph.PREVIOUS; else -> Glyph.PLAY }
        is Act.Play -> Glyph.MUSIC
        is Act.Alarm, is Act.Alarms -> Glyph.ALARM
        is Act.Remind -> if (ring) Glyph.ALARM else Glyph.BELL
        is Act.Event, is Act.Agenda -> Glyph.CALENDAR
        is Act.Wait -> Glyph.WAIT
        is Act.Later -> acts.firstOrNull()?.glyph ?: Glyph.WAIT
        is Act.Briefly -> act.glyph
        is Act.Call -> Glyph.CALL
        is Act.Mail -> Glyph.MAIL
        is Act.Inbox -> Glyph.BELL
        Act.CopyCode, is Act.Copy -> Glyph.COPY
        is Act.Share -> Glyph.SHARE
        is Act.Directions -> Glyph.ROUTE
        is Act.Weather -> Glyph.CLOUD
        is Act.Search -> Glyph.SEARCH
        is Act.Link, is Act.Translate -> Glyph.GLOBE
        is Act.Settings -> Glyph.SLIDERS
        is Act.Toggle -> what.glyph
        is Act.Press -> when (key) { Key.HOME -> Glyph.HOME; Key.BACK -> Glyph.BACK; Key.LOCK -> Glyph.LOCK; Key.NOTIFICATIONS -> Glyph.BELL; Key.QUICK_SETTINGS -> Glyph.SLIDERS; Key.POWER -> Glyph.PLUG; Key.SCREENSHOT -> Glyph.CAMERA; else -> Glyph.APPS }
        is Act.Camera -> Glyph.CAMERA
        is Act.Tap, is Act.Touch, is Act.Teach -> Glyph.TAP
        is Act.Type -> Glyph.KEYBOARD
        is Act.Scroll -> Glyph.SCROLL
        is Act.Zoom -> Glyph.SEARCH
        Act.ReadScreen, Act.Letters -> Glyph.EYE
        is Act.Uninstall -> Glyph.TRASH
        is Act.Note -> if (list == null) Glyph.NOTE else Glyph.LIST
        is Act.Notes -> if (list == null) Glyph.NOTE else Glyph.LIST
        is Act.Forget -> Glyph.TRASH
        is Act.Tell -> when (fact) { Fact.BATTERY -> Glyph.BATTERY; Fact.TIME, Fact.UPTIME -> Glyph.TIMER; Fact.DATE -> Glyph.CALENDAR; Fact.NEXT_ALARM -> Glyph.ALARM; Fact.VOLUME -> Glyph.VOLUME; Fact.NOW_PLAYING -> Glyph.MUSIC; Fact.NETWORK -> Glyph.WIFI; Fact.RADIO -> radio?.glyph ?: Glyph.WIFI; Fact.DEEDS -> Glyph.LIST; else -> Glyph.HELP }
        is Act.Chance -> Glyph.DICE
        is Act.Run -> Glyph.PLAY
        is Act.Plans -> if (op == dev.tara.engine.PlanOp.DROP) Glyph.TRASH else if (op == dev.tara.engine.PlanOp.SHOW) Glyph.LIST else Glyph.BELL
        is Act.Automate -> Glyph.BOLT
        is Act.Self -> when (op) { SelfOp.UNDO -> Glyph.UNDO; SelfOp.AGAIN -> Glyph.ROTATE; SelfOp.STOP -> Glyph.STOP; SelfOp.HELP -> Glyph.HELP; SelfOp.SLEEP -> Glyph.PAUSE; SelfOp.WAKE -> Glyph.MIC; SelfOp.GO_ON -> Glyph.PLAY; SelfOp.FRESH -> Glyph.PLUS; SelfOp.SECRET -> Glyph.LOCK; SelfOp.UPDATE -> Glyph.DOWNLOAD; SelfOp.FEEDBACK -> Glyph.MESSAGE; SelfOp.STAR -> Glyph.STAR }
        is Act.Game -> Glyph.PAWN
        is Act.Draw, is Act.Edit -> Glyph.BRUSH
        is Act.Snap, is Act.Fetch -> Glyph.CAMERA
        is Act.Post -> Glyph.SHARE
        is Act.Give -> Glyph.MESSAGE
        Act.Keep -> Glyph.DOWNLOAD
        is Act.Watch, is Act.Point -> Glyph.EYE
        is Act.Numbers -> Glyph.LIST
        is Act.Drag -> Glyph.TAP
        is Act.Seek -> Glyph.SCROLL
        is Act.Job -> Glyph.WAND
        is Act.Compose, is Act.Draft, is Act.Rewrite -> Glyph.PENCIL
        is Act.Learn -> Glyph.NOTE
        is Act.Yours, Act.Trust -> Glyph.SHIELD
        is Act.Ask -> Glyph.HELP
        is Act.TimerControl -> if (op == ClockOp.PAUSE) Glyph.PAUSE else Glyph.TIMER
        else -> domain.glyph
    }
