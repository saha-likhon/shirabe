package app.bbmplay.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import app.bbmplay.*
import app.bbmplay.data.*
import kotlinx.coroutines.*
import kotlin.math.*

/** A wheel at a radius of one: a rim with [teeth] narrow teeth, three spokes and a hub with a hole. */
private fun wheel(teeth: Int, root: Float, rim: Float, spoke: Float, hub: Float, hole: Float): Path { val out = Path(); val step = 2 * PI / teeth
    fun to(r: Float, a: Double, first: Boolean = false) { val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat(); if (first) out.moveTo(x, y) else out.lineTo(x, y) }
    // Each tooth narrows a little towards its tip, and its corners are taken off.
    for (i in 0 until teeth) { val a = i * step; to(root, a - step * 0.30, i == 0); to(0.965f, a - step * 0.215); to(1f, a - step * 0.15); to(1f, a + step * 0.15); to(0.965f, a + step * 0.215); to(root, a + step * 0.30); to(root, a + step * 0.5) }; out.close()
    fun disc(r: Float) = Path().apply { addOval(Rect(Offset.Zero, r)) }
    var all = Path.combine(PathOperation.Difference, out, disc(rim)); all = Path.combine(PathOperation.Union, all, disc(hub))
    for (k in 0 until 3) all = Path.combine(PathOperation.Union, all, Path().apply { addRect(Rect(-spoke / 2, -(rim + 0.03f), spoke / 2, 0f)); transform(Matrix().apply { rotateZ(120f * k) }) })
    return Path.combine(PathOperation.Difference, all, disc(hole)) }
private val fine by lazy { wheel(28, 0.875f, 0.70f, 0.105f, 0.235f, 0.115f) }
private val plain by lazy { wheel(14, 0.84f, 0.69f, 0.125f, 0.19f, 0.0001f) }

/** The sign of the settings: a wheel of polished metal in a soft tile. The light stays where it is while the wheel turns: [turn] in degrees. */
@Composable fun Gear(size: Dp, modifier: Modifier = Modifier, turn: () -> Float = { 0f }) { val dark = paint.dark; val sh = RoundedCornerShape(size * 0.27f)
    Canvas(modifier.size(size).shadow(size * 0.09f, sh, spotColor = Color.Black.copy(0.5f), ambientColor = Color.Black.copy(0.3f)).clip(sh).background(Brush.verticalGradient(if (dark) listOf(Color(0xFF6B707C), Color(0xFF3A3D46), Color(0xFF24262C)) else listOf(Color(0xFFFDFDFE), Color(0xFFE2E5EB), Color(0xFFBFC4CE)))).border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(if (dark) 0.42f else 1f), Color.White.copy(if (dark) 0.06f else 0.35f))), sh)) { val r = this.size.minDimension * 0.385f; val c = center; val a = turn(); val lift = this.size.minDimension * 0.022f
        fun put(dy: Float, b: Brush, z: Float = r) = withTransform({ translate(c.x, c.y + dy); rotate(a, Offset.Zero); scale(z, z, Offset.Zero) }) { drawPath(fine, b) }
        // Light from above, reckoned back into the turned wheel.
        val w = (-a - 90f) * PI.toFloat() / 180f; val o = Offset(cos(w), sin(w))
        put(lift * 1.9f, SolidColor(Color.Black.copy(if (dark) 0.30f else 0.12f)), r * 1.02f); put(lift, SolidColor(if (dark) Color(0xFF14151A) else Color.White.copy(0.9f)))
        put(0f, Brush.linearGradient(if (dark) listOf(Color.White, Color(0xFFD5D9E1), Color(0xFF9EA4B0)) else listOf(Color(0xFF7A808C), Color(0xFF4A4E58), Color(0xFF2B2E35)), o, -o)) } }

/** The way to the settings, the same in every place. It turns under the finger; held down, it offers the looks. */
@Composable fun GearB(size: Dp = 46.dp) { val app = LocalApp.current; val menu = LocalMenu.current; val d by app.library.data.collectAsState(); val still = LocalStill.current; val turn = remember { Animatable(0f) }; val sc = rememberCoroutineScope()
    // A quarter of a turn as the page comes in: it is seen, and then it rests.
    LaunchedEffect(Unit) { if (!still) { turn.snapTo(-90f); turn.animateTo(0f, spring(0.55f, 60f)) } }
    Box(Modifier.size(size).tap(CircleShape, sink = 0.86f, hold = { menu(Menu.Quick("Settings", acts = Looks.mapIndexed { i, n -> QuickAct(if (i == 3) Icons.Rounded.LightMode else if (i == 0) Icons.Rounded.Contrast else Icons.Rounded.DarkMode, n, on = d.settings.look.ordinal == i) { app.library.settings { it.copy(look = Look.entries[i]) } } } + QuickAct(Icons.Rounded.Tune, "Studio") { app.nav.go(Page.Studio) })) }) { sc.launch { if (!still) turn.animateTo(turn.targetValue + 90f, spring(0.5f, 160f)) }; app.nav.part = ""; app.nav.go(Page.SettingsPage) }.semantics { contentDescription = "Settings" }, contentAlignment = Alignment.Center) { Gear(size * 0.80f) { turn.value } } }

/** A page's sign in a bar or rail, all in one colour. The wheel of the settings turns when they open. */
@Composable fun Sign(gear: Boolean, on: Boolean, size: Dp, color: Color, line: @Composable () -> Unit) { if (!gear) return line(); val still = LocalStill.current; val a = animateFloatAsState(if (on) 120f else 0f, if (still) snap() else spring(0.6f, 70f), label = "gear")
    Canvas(Modifier.size(size)) { val r = this.size.minDimension * 0.49f; withTransform({ translate(center.x, center.y); rotate(a.value, Offset.Zero); scale(r, r, Offset.Zero) }) { drawPath(plain, color) } } }
