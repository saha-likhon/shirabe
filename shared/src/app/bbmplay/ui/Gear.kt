package app.bbmplay.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import app.bbmplay.*
import app.bbmplay.data.*
import kotlinx.coroutines.*
import kotlin.math.*

/** The outline of the wheel at a radius of one: eight soft teeth and a hole for the axle. */
private val wheel by lazy { Path().apply { fillType = PathFillType.EvenOdd; for (i in 0 until 240) { val a = i * 2 * PI / 240; val r = 0.865 + 0.135 * tanh(2.7 * cos(8 * a)) / tanh(2.7); val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat(); if (i == 0) moveTo(x, y) else lineTo(x, y) }; close(); addOval(Rect(Offset.Zero, 0.36f)) } }

/** A wheel of brushed metal with real depth. The light stays where it is while the wheel turns: [turn] in degrees. */
@Composable fun Gear(size: Dp, modifier: Modifier = Modifier, turn: () -> Float = { 0f }) { val p = paint; val lead = p.accent; val dark = p.dark
    Canvas(modifier.size(size)) { val deep = this.size.minDimension * 0.10f; val r = this.size.minDimension / 2 - deep * 0.62f; val c = Offset(this.size.width / 2, this.size.height / 2 - deep * 0.42f); val a = turn()
        fun put(dy: Float, z: Float, b: Brush, style: DrawStyle = Fill) = withTransform({ translate(c.x, c.y + dy); rotate(a, Offset.Zero); scale(z, z, Offset.Zero) }) { drawPath(wheel, b, style = style) }
        // Light from the upper left, reckoned back into the turned wheel.
        fun light(vararg l: Pair<Float, Color>): Brush { val w = (-a - 125f) * PI.toFloat() / 180f; val o = Offset(cos(w), sin(w)); return Brush.linearGradient(*l, start = o, end = -o) }
        drawOval(Brush.radialGradient(listOf(Color.Black.copy(if (dark) 0.55f else 0.28f), Color.Transparent), Offset(c.x, c.y + r + deep * 0.7f), r * 0.95f), Offset(c.x - r, c.y + r * 0.72f), Size(r * 2, r * 0.5f))
        // The thickness of the metal, from the back to the front.
        for (k in 5 downTo 1) put(deep * k / 5f, r, SolidColor(lerp(Color(0xFF6E7685), Color(0xFF2A2E38), k / 5f)))
        put(0f, r, light(0f to Color.White, 0.42f to Color(0xFFD3D9E3), 0.72f to Color(0xFFA3ACBB), 1f to Color(0xFF7F8898)))
        put(0f, r * 0.985f, light(0f to Color.White, 0.5f to Color.White.copy(0.15f), 1f to Color.Black.copy(0.22f)), Stroke(0.045f))
        // A turned groove, and the ring round the axle in the colour of the app.
        drawCircle(Color.Black.copy(0.20f), r * 0.645f, c, style = Stroke(r * 0.045f)); drawCircle(Color.White.copy(0.65f), r * 0.645f, c + Offset(0f, r * 0.035f), style = Stroke(r * 0.02f))
        drawCircle(Brush.linearGradient(listOf(lerp(lead, Color.White, 0.45f), lead, lerp(lead, Color.Black, 0.35f)), c - Offset(r, r) * 0.42f, c + Offset(r, r) * 0.42f), r * 0.42f, c, style = Stroke(r * 0.13f)) } }

/** The way to the settings, the same in every place. It turns under the finger; held down, it offers the looks. */
@Composable fun GearB(size: Dp = 46.dp) { val app = LocalApp.current; val menu = LocalMenu.current; val d by app.library.data.collectAsState(); val still = LocalStill.current; val turn = remember { Animatable(0f) }; val sc = rememberCoroutineScope()
    // A quarter of a turn as the page comes in: it is seen, and then it rests.
    LaunchedEffect(Unit) { if (!still) { turn.snapTo(-90f); turn.animateTo(0f, spring(0.55f, 60f)) } }
    Box(Modifier.size(size).tap(CircleShape, sink = 0.86f, hold = { menu(Menu.Quick("Settings", acts = Looks.mapIndexed { i, n -> QuickAct(if (i == 3) Icons.Rounded.LightMode else if (i == 0) Icons.Rounded.Contrast else Icons.Rounded.DarkMode, n, on = d.settings.look.ordinal == i) { app.library.settings { it.copy(look = Look.entries[i]) } } } + QuickAct(Icons.Rounded.Tune, "Studio") { app.nav.go(Page.Studio) })) }) { sc.launch { if (!still) turn.animateTo(turn.targetValue + 90f, spring(0.5f, 160f)) }; app.nav.go(Page.SettingsPage) }.semantics { contentDescription = "Settings" }, contentAlignment = Alignment.Center) { Gear(size * 0.82f) { turn.value } } }

/** A page's sign in a bar or rail. The settings are the wheel, which turns when they open; all others are drawn in lines. */
@Composable fun Sign(gear: Boolean, on: Boolean, size: Dp, line: @Composable () -> Unit) { if (!gear) return line(); val still = LocalStill.current; val a = animateFloatAsState(if (on) 135f else 0f, if (still) snap() else spring(0.55f, 70f), label = "gear"); Gear(size * 1.12f) { a.value } }
