package com.novelreader.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Receives an EPUB opened or shared from another app, adds it and shows its book page. */
class ImportActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = incoming() ?: return finish()
        setContent {
            DarkTheme {
                Box(Modifier.fillMaxSize().background(Page), contentAlignment = Alignment.Center) { Text("Adding book…") }
            }
        }
        val library = Library(applicationContext)
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { library.import(uri) } }
                .onSuccess { id ->
                    // A fresh task, so that Back goes to the library and not to the other app.
                    startActivities(
                        arrayOf(
                            Intent(this@ImportActivity, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                            Intent(this@ImportActivity, BookActivity::class.java).putExtra(ReaderActivity.BOOK_ID, id),
                        )
                    )
                }
                .onFailure {
                    Toast.makeText(applicationContext, "Could not add book: ${it.message}", Toast.LENGTH_LONG).show()
                }
            finish()
        }
    }

    private fun incoming(): Uri? = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND ->
            if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        else -> null
    }?.takeIf { it.scheme == "content" }
}
