package com.novelreader.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun path(data: String) = PathParser().parsePathString(data).toPath()

private val ear = path("M1 17 C1.5 10 3 3 4.5 1.2 Q5.5 0 7 1 C11 3.5 16 8 20 13 L20 17 Z")
private val earInside = path("M4.5 14 C4.7 10 5.3 6 6.3 4.5 C9 6.5 12 9.5 14 12.5 Z")
private val EarShade = Color(0xFF7B62C9)

/** Two ears poking out above the top edge. Apply before clipping the shape they sit on. */
fun Modifier.catEars(width: Dp, height: Dp, rise: Dp, inset: Dp) = drawBehind {
    fun DrawScope.one() = translate(inset.toPx(), -rise.toPx()) {
        scale(width.toPx() / 20f, height.toPx() / 17f, Offset.Zero) {
            drawPath(ear, Accent)
            drawPath(earInside, EarShade)
        }
    }
    one()
    scale(-1f, 1f) { one() }
}

@Composable
fun CatButton(text: String, modifier: Modifier = Modifier, icon: Glyph? = null, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier.shrinkOnPress(press).catEars(24.dp, 20.dp, 14.dp, 8.dp).clip(RoundedCornerShape(18.dp))
            .background(Accent).clickable(press, LocalIndication.current, onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, Modifier.padding(end = 8.dp), size = 18.dp, color = Page)
            Text(text, color = Page, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

private val face = path(
    "M3 11.2 L4.1 3.5 a0.8 0.8 0 0 1 1.3 -0.5 L10 7.1 a8.2 8.2 0 0 1 4 0 l4.6 -4.1 a0.8 0.8 0 0 1 1.3 0.5 " +
        "l1.1 7.7 c0.5 5.8 -3.2 9.5 -9 9.5 s-9.5 -3.7 -9 -9.5 Z"
)
private val nose = path("M11 14.6 l1 -0.6 l1 0.6 l-1 1.1 Z")
/** The head on the reading page's bar, dimmed so that it doesn't draw the eye. */
private val DimCat = Color(0xFF6E5DA6)

/** A small cat head, drawn in a 24 x 24 box scaled to [side] pixels. */
private fun DrawScope.catHead(side: Float, color: Color = Accent) = scale(side / 24f, Offset.Zero) {
    drawPath(face, color)
    drawOval(Page, Offset(7.3f, 10.65f), Size(2f, 2.7f))
    drawOval(Page, Offset(14.7f, 10.65f), Size(2f, 2.7f))
    drawPath(nose, Page)
}

/** Progress line with the cat sitting at the current position. */
@Composable
fun CatProgress(fraction: Float, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(22.dp)) {
        val line = 5.dp.toPx()
        val top = (size.height - line) / 2
        val at = size.width * fraction.coerceIn(0f, 1f)
        val round = CornerRadius(line / 2)
        drawRoundRect(Track, Offset(0f, top), Size(size.width, line), round)
        drawRoundRect(Accent, Offset(0f, top), Size(at, line), round)
        val head = 20.dp.toPx()
        translate((at - head / 2).coerceIn(0f, size.width - head), (size.height - head) / 2) { catHead(head) }
    }
}

/** The height of [ChapterBar], which the pages are kept clear of. */
val CHAPTER_BAR = 32.dp

/**
 * The dim progress line above a chapter. Tapping or dragging it moves through the chapter:
 * [onScrub] is given the point under the finger, 0 to 1, and [onDone] is called on letting go.
 */
@Composable
fun ChapterBar(fraction: Float, onScrub: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val scrub by rememberUpdatedState(onScrub)
    val done by rememberUpdatedState(onDone)
    val shown = (dragged ?: fraction).coerceIn(0f, 1f)
    val held = dragged != null
    var width by remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxWidth().height(CHAPTER_BAR)) {
        Row(Modifier.fillMaxSize().padding(end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(
                Modifier.weight(1f).fillMaxHeight()
                    .pointerInput(Unit) {
                        val inset = 24.dp.toPx()
                        awaitEachGesture {
                            fun move(x: Float) {
                                val to = ((x - inset) / (size.width - inset)).coerceIn(0f, 1f)
                                dragged = to
                                scrub(to)
                            }
                            val down = awaitFirstDown()
                            down.consume()
                            move(down.position.x)
                            drag(down.id) { it.consume(); move(it.position.x) }
                            dragged = null
                            done()
                        }
                    }
                    .padding(start = 24.dp)
                    .onSizeChanged { width = it.width },
            ) {
                val line = (if (held) 5.dp else 3.dp).toPx()
                val top = (size.height - line) / 2
                val at = size.width * shown
                val round = CornerRadius(line / 2)
                drawRoundRect(CardFill, Offset(0f, top), Size(size.width, line), round)
                drawRoundRect(Line, Offset(0f, top), Size(at, line), round)
                val head = (if (held) 26.dp else 16.dp).toPx()
                translate((at - head / 2).coerceIn(-head / 4, size.width - head * 3 / 4), (size.height - head) / 2) { catHead(head, DimCat) }
            }
            Text(
                "${(shown * 100).roundToInt()}%", fontSize = 12.sp, color = Faded, textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 12.dp).width(34.dp),
            )
        }
        // Below the finger, which would otherwise hide the number.
        if (held) {
            Text(
                "${(shown * 100).roundToInt()}%", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink, textAlign = TextAlign.Center,
                modifier = Modifier.offset {
                    IntOffset(24.dp.roundToPx() + (width * shown).roundToInt() - 27.dp.roundToPx(), 50.dp.roundToPx())
                }.width(54.dp).clip(RoundedCornerShape(10.dp)).background(Selected).padding(vertical = 5.dp),
            )
        }
    }
}

private val faceAsleep = path("M6.5 13 q2 2 4 0 M13.5 13 q2 2 4 0")
private val plainFace = path("M3 2 L9 7 Q12 6 15 7 L21 2 L22 13 Q21 22 12 22 Q3 22 2 13 Z")

/** The cat on an empty screen, eyes shut or open. */
@Composable
fun CatFace(asleep: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        scale(size.width / 24f, Offset.Zero) {
            drawPath(plainFace, Accent)
            if (asleep) {
                drawPath(faceAsleep, Page, style = Stroke(1.2f, cap = StrokeCap.Round))
            } else {
                drawOval(Page, Offset(6.9f, 11.1f), Size(3.2f, 3.8f))
                drawOval(Page, Offset(13.9f, 11.1f), Size(3.2f, 3.8f))
            }
        }
    }
}

/** Marks a chapter as read. */
@Composable
fun Paw(modifier: Modifier = Modifier) {
    Canvas(modifier.size(14.dp)) {
        scale(size.width / 24f, Offset.Zero) {
            drawOval(Accent, Offset(6f, 11.5f), Size(12f, 10f))
            drawCircle(Accent, 2.6f, Offset(4f, 11f))
            drawCircle(Accent, 2.8f, Offset(9f, 5.5f))
            drawCircle(Accent, 2.8f, Offset(15f, 5.5f))
            drawCircle(Accent, 2.6f, Offset(20f, 11f))
        }
    }
}

private val peekBody = path("M24 86 V46 L30 4 L53 27 Q66 23 79 27 L102 4 L108 46 V86 Z")
private val peekEars = path("M34 17 L34 34 L47 28 Z M98 17 L98 34 L85 28 Z")
private val peekFace = path(
    "M37 49 Q50 47 61 54 Q57 67 45 65 Q37 62 37 49 Z " +
        "M95 49 Q82 47 71 54 Q75 67 87 65 Q95 62 95 49 Z M62 70 H70 L66 75 Z"
)

/** The icon's cat, peeking over a ledge. */
@Composable
fun PeekingCat(modifier: Modifier = Modifier) {
    Canvas(modifier.size(66.dp, 50.dp)) {
        scale(size.width / 132f, Offset.Zero) {
            drawPath(peekBody, Accent)
            drawPath(peekEars, EarShade)
            drawPath(peekFace, Page)
            listOf(26f to 66f to (4f to 62f), 26f to 73f to (5f to 76f), 106f to 66f to (128f to 62f), 106f to 73f to (127f to 76f))
                .forEach { (from, to) ->
                    drawLine(Muted, Offset(from.first, from.second), Offset(to.first, to.second), 2.5f)
                }
            drawRoundRect(Line, Offset(8f, 84f), Size(116f, 7f), CornerRadius(3.5f))
            drawOval(Accent, Offset(30f, 76f), Size(26f, 18f))
            drawOval(Accent, Offset(76f, 76f), Size(26f, 18f))
        }
    }
}
