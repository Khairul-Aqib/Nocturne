package com.novelreader.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** How chapters are drawn. [font], [spacing] and [margins] are choices 0 to 2. */
data class Reading(
    val fontSize: Float = 1f,
    val font: Int = 0,
    val spacing: Int = 1,
    val margins: Int = 1,
    val keepOn: Boolean = false,
) {
    fun resized(step: Float) = copy(fontSize = ((fontSize + step) * 10).roundToInt().coerceIn(7, 22) / 10f)

    fun save(context: Context) = context.getSharedPreferences("reader", Context.MODE_PRIVATE).edit()
        .putFloat("fontSize", fontSize).putInt("font", font).putInt("spacing", spacing)
        .putInt("margins", margins).putBoolean("keepOn", keepOn).apply()

    companion object {
        fun load(context: Context): Reading {
            val saved = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
            return Reading(
                saved.getFloat("fontSize", 1f), saved.getInt("font", 0), saved.getInt("spacing", 1),
                saved.getInt("margins", 1), saved.getBoolean("keepOn", false),
            )
        }
    }
}

/** A row of choices, one of them picked. */
@Composable
fun Segments(labels: List<String>, picked: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(if (i == picked) Accent else Selected)
                    .clickable { onPick(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, color = if (i == picked) Page else Ink, fontWeight = if (i == picked) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
fun ReadingOptions(value: Reading, onChange: (Reading) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable
        fun name(text: String) = Text(text, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
        name("Font")
        Segments(listOf("Serif", "Sans", "Dyslexic"), value.font) { onChange(value.copy(font = it)) }
        name("Line spacing")
        Segments(listOf("Tight", "Normal", "Loose"), value.spacing) { onChange(value.copy(spacing = it)) }
        name("Margins")
        Segments(listOf("Narrow", "Normal", "Wide"), value.margins) { onChange(value.copy(margins = it)) }
        name("Text size")
        Segments(listOf("A−", "${(value.fontSize * 100).roundToInt()}%", "A+"), -1) {
            if (it != 1) onChange(value.resized(if (it == 0) -0.1f else 0.1f))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Keep screen on", Modifier.weight(1f), fontSize = 14.sp, color = Ink)
            Switch(value.keepOn, { onChange(value.copy(keepOn = it)) })
        }
    }
}
