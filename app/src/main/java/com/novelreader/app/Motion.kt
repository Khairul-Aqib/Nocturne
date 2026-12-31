package com.novelreader.app

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** How long movements take, in milliseconds. */
const val MOVE = 220

/** Shrinks slightly while [source] is being pressed. */
@Composable
fun Modifier.shrinkOnPress(source: InteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "press")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Slides this screen in over the one before, and back out on leaving. */
fun Activity.slideScreen() {
    if (Build.VERSION.SDK_INT >= 34) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, R.anim.open_enter, R.anim.open_exit)
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.close_enter, R.anim.close_exit)
    }
}
