package com.novelreader.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The picked picture, shrunk to cover size. */
private fun readPicture(context: Context, uri: Uri): Bitmap? = runCatching {
    fun open() = context.contentResolver.openInputStream(uri) ?: error("Cannot read that picture")
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, size) }
    var sample = 1
    while (size.outHeight / (sample * 2) >= 900) sample *= 2
    open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
}.getOrNull()

@Composable
fun EditBook(library: Library, book: Book, onClose: () -> Unit) {
    val context = LocalContext.current
    val fileAuthor = remember { library.fileAuthor(book.id) }
    var title by remember { mutableStateOf(book.title) }
    var author by remember { mutableStateOf(book.author ?: fileAuthor) }
    var picked by remember { mutableStateOf<Bitmap?>(null) }
    var reset by remember { mutableStateOf(false) }
    val saved = remember(reset) {
        val file = if (reset) library.fileCover(book.id) else library.coverFile(book.id)
        BitmapFactory.decodeFile(file.path)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        picked = readPicture(context, uri)
        if (picked == null) Toast.makeText(context, "Could not read that picture", Toast.LENGTH_SHORT).show()
    }

    fun save() {
        val current = library.book(book.id) ?: return onClose()
        if (reset) library.customCover(book.id).delete()
        picked?.let { image -> library.customCover(book.id).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val original = current.fileTitle ?: current.title
        val name = title.trim().ifEmpty { original }
        library.save(
            current.copy(
                title = name,
                fileTitle = if (name == original) null else original,
                author = author.trim().takeIf { it.isNotEmpty() && it != fileAuthor },
            )
        )
        onClose()
    }

    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Page).systemBarsPadding().imePadding()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(Glyph.BACK, "Back", onClick = onClose)
            Text("Edit book", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = ::save) { Text("Save", color = Accent, fontWeight = FontWeight.Bold) }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(140.dp, 200.dp).clip(RoundedCornerShape(12.dp)).background(Bar).clickable { picker.launch("image/*") },
                contentAlignment = Alignment.Center,
            ) {
                (picked ?: saved)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            TextButton(onClick = { picker.launch("image/*") }) { Text("Change cover", color = Accent) }
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Title") })
            OutlinedTextField(author, { author = it }, Modifier.fillMaxWidth(), label = { Text("Author") }, singleLine = true)
            TextButton(
                onClick = {
                    title = book.fileTitle ?: book.title
                    author = fileAuthor
                    picked = null
                    reset = true
                }
            ) { Text("Reset to the file's details", color = Muted, fontSize = 13.sp) }
        }
    }
}
