package com.novelreader.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Asks for the words that mark a line to hide. */
@Composable
fun HideContainingDialog(start: String, onDismiss: () -> Unit, onHide: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hide any line containing") },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("[Translator") }) },
        // Very short words would hide most of the book.
        confirmButton = { TextButton(enabled = plain(text).length >= 3, onClick = { onHide(plain(text)) }) { Text("Hide") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun HiddenTextScreen(library: Library, id: String, onClose: () -> Unit) {
    var lines by remember { mutableStateOf(library.hiddenLines(id)) }
    var adding by remember { mutableStateOf(false) }
    fun keep(new: List<HiddenLine>) {
        library.saveHiddenLines(id, new)
        lines = new
    }

    BackHandler(onBack = onClose)
    // The pointerInput stops touches reaching the book page underneath.
    Column(Modifier.fillMaxSize().background(Page).pointerInput(Unit) {}.systemBarsPadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(Glyph.BACK, "Back", onClick = onClose)
            Text("Hidden text", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            IconTap(Glyph.PLUS, "Add a line to hide", color = Accent) { adding = true }
        }
        Text(
            if (lines.isEmpty()) "Nothing hidden. Long-press a line while reading, or tap the plus."
            else "Lines hidden while reading this book. The file is not changed.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(lines) { line ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardFill).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(line.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(if (line.exact) "Exact line" else "Lines containing", fontSize = 12.sp, color = Muted)
                    }
                    IconTap(Glyph.CLOSE, "Show this line again") { keep(lines - line) }
                }
            }
        }
    }
    if (adding) {
        HideContainingDialog("", { adding = false }) {
            keep((lines + HiddenLine(it, exact = false)).distinct())
            adding = false
        }
    }
}
