package dev.tara.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.staticCompositionLocalOf

/** True when the person asked the phone for less movement. Everything still changes, it just doesn't travel. */
val LocalStill = staticCompositionLocalOf { false }

val Glide = CubicBezierEasing(.2f, .0f, .0f, 1f)
val Rush = CubicBezierEasing(.3f, .0f, .1f, 1f)
