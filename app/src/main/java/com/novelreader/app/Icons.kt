package com.novelreader.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Line icons drawn in a 24 x 24 box, in the same weight as the bottom bar's. */
enum class Glyph(data: String) {
    SEARCH("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0-13 0 M16 16l4.5 4.5"),
    SORT("M4 7h16M7 12h10M10 17h4"),
    CLOCK("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0 M12 7.5V12l3 2"),
    LETTERS("M4 18l4-12 4 12M5.5 14h5M15 6h5l-5 6h5"),
    CALENDAR("M7 5.5h10a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3v-9a3 3 0 0 1 3-3z M4 10.5h16M8 3.5v4M16 3.5v4"),
    LINES("M5 9h14M5 15h14"),
    CHECK("M5 12.5l4.5 4.5L19 7.5"),
    CLOSE("M6 6l12 12M18 6L6 18"),
    TO_TOP("M5 4h14M12 20V9M7 13.5L12 8.5l5 5"),
    FOLDER("M3.5 7.5a2 2 0 0 1 2-2H10l2.5 2.5h6a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z"),
    PENCIL("M4 20l1-4.5L15.5 5a2.1 2.1 0 0 1 3 0l.5.5a2.1 2.1 0 0 1 0 3L8.5 19z M14 6.5l3.5 3.5"),
    TRASH("M4.5 7h15M9 7V5.5A1.5 1.5 0 0 1 10.5 4h3A1.5 1.5 0 0 1 15 5.5V7M6.5 7l1 12a1.5 1.5 0 0 0 1.5 1.4h6a1.5 1.5 0 0 0 1.5-1.4l1-12M10 11v5.5M14 11v5.5"),
    MERGE("M6 4v3c0 4 6 4 6 8v5M18 4v3c0 4-6 4-6 8M9 17.5l3 3 3-3"),
    NONE("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0 M6 18L18 6"),
    BOOK("M12 6.5C10 5 7 4.5 4 5v13c3-.5 6 0 8 1.5 2-1.5 5-2 8-1.5V5c-3-.5-6 0-8 1.5z M12 6.5v13"),
    FLAG("M6 21V4M6 5h11l-2.5 3.5L17 12H6"),
    BOOKMARK("M7 4h10v16l-5-3.5L7 20z"),
    PLUS("M12 5v14M5 12h14"),
    EYE("M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z M9.2 12a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0-5.6 0"),
    EYE_OFF("M4 4l16 16M9.5 6c.8-.3 1.6-.5 2.5-.5 6 0 9.5 6.5 9.5 6.5a16 16 0 0 1-2.6 3.4M6.5 7.500C4 9.2 2.5 12 2.5 12S6 18.5 12 18.5c1.5 0 2.8-.4 4-1"),
    UP_TO("M9 7h11M9 12h11M9 17h11M3.5 12.5L5 14l2.500-3"),
    BACK("M19.5 12h-15M10.5 6l-6 6 6 6"),
    MORE("M12 5.5v.01M12 12v.01M12 18.500v.01"),
    PLAY("M8 5.500l11 6.500-11 6.500z"),
    LEFT("M15 5l-7 7 7 7"),
    RIGHT("M9 5l7 7-7 7"),
    UP("M5 15l7-7 7 7"),
    CLOUD("M7 18.5h10a4 4 0 0 0 .6-7.95A5.5 5.5 0 0 0 7 9.2 4.7 4.7 0 0 0 7 18.5z"),
    DOWNLOAD("M12 4v11M7.5 11l4.5 4.5 4.5-4.5M5 20h14"),
    UPLOAD("M7 18h-.5a4 4 0 0 1-.3-8A6 6 0 0 1 17.8 10.5 3.8 3.8 0 0 1 17.5 18H17M12 20.5V12M9 14.5l3-3 3 3"),
    DOWN("M5 9l7 7 7-7"),
    ARROW_UP("M12 19V5M6 11l6-6 6 6"),
    ARROW_DOWN("M12 5v14M6 13l6 6 6-6"),
    LIST("M9 7h11M9 12h11M9 17h11M4.5 7v.01M4.5 12v.01M4.5 17v.01");

    val path = PathParser().parsePathString(data).toPath()
}

/** [says] is read out by screen readers; leave it out where text beside the icon says it. */
@Composable
fun Icon(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = Ink, says: String? = null) {
    val named = if (says != null) modifier.semantics { contentDescription = says } else modifier
    Canvas(named.size(size)) {
        scale(this.size.width / 24f, Offset.Zero) {
            drawPath(glyph.path, color, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** An icon to tap, optionally on a soft square. */
@Composable
fun IconTap(
    glyph: Glyph,
    says: String,
    modifier: Modifier = Modifier,
    tile: Boolean = false,
    on: Boolean = false,
    enabled: Boolean = true,
    color: Color = Ink,
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier.padding(3.dp).shrinkOnPress(press).size(42.dp).clip(RoundedCornerShape(14.dp))
            .background(if (on) Selected else if (tile) CardFill else Color.Transparent)
            .clickable(press, LocalIndication.current, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, color = if (!enabled) Line else if (on) Accent else color, says = says) }
}

/** One choice in a menu or dialog. The chosen one gets the paw. */
@Composable
fun ChoiceRow(glyph: Glyph, text: String, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(if (chosen) Selected else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(glyph, size = 20.dp)
        Text(
            text, Modifier.weight(1f).padding(horizontal = 12.dp), fontSize = 14.sp, color = Ink,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (chosen) Paw(Modifier.size(18.dp))
    }
}

/** A tile-and-label button in a selection bar. */
@Composable
fun BarAction(glyph: Glyph, label: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) Color(0xFFFF9A9A) else Ink
    val press = remember { MutableInteractionSource() }
    androidx.compose.foundation.layout.Column(
        modifier.shrinkOnPress(press).clickable(press, null, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(46.dp, 36.dp).clip(RoundedCornerShape(13.dp)).background(if (danger) Color(0xFF3B1F33) else Selected),
            contentAlignment = Alignment.Center,
        ) { Icon(glyph, color = color) }
        Text(label, fontSize = 11.sp, color = color, modifier = Modifier.padding(top = 5.dp))
    }
}
