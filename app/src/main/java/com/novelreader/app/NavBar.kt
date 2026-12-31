package com.novelreader.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Tab(val label: String, data: String) {
    HOME("Home", "M5 20V5l4.5 3.5h5L19 5v15z M10 20v-4a2 2 0 0 1 4 0v4"),
    HISTORY("History", "M4.5 12V3.5L9 5.8a8.5 8.5 0 0 1 6 0l4.5-2.3V12a7.5 8.5 0 0 1-15 0z M12 9v4l2.5 1.5"),
    SETTINGS(
        "Settings",
        "M4 7h9M19 7h1M4 17h1M11 17h9 M13.4 7a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0-5.2 0 M5.4 17a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0-5.2 0",
    );

    val icon = PathParser().parsePathString(data).toPath()
}

@Composable
fun NavBar(selected: Tab, onSelect: (Tab) -> Unit) {
    Row(Modifier.fillMaxWidth().background(CardFill).navigationBarsPadding().height(70.dp)) {
        Tab.entries.forEach { tab ->
            val color = if (tab == selected) Accent else Faded
            Column(
                Modifier.weight(1f).clickable { onSelect(tab) }.height(70.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(Modifier.padding(top = 11.dp, bottom = 4.dp).size(28.dp)) {
                    scale(size.width / 24f, Offset.Zero) {
                        drawPath(tab.icon, color, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                Text(tab.label, fontSize = 12.sp, color = color, fontWeight = if (tab == selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
