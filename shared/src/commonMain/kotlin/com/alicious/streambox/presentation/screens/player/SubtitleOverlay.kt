package com.alicious.streambox.presentation.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 4.5 % of the video surface height, clamped to 16–30 sp so it stays readable in portrait and landscape. */
fun subtitleFontSizeSp(surfaceHeightDp: Float): Float = (surfaceHeightDp * 45f / 1_000f).coerceIn(16f, 30f)

/** Keeps the text above the bottom controls while they show: seek bar row, controls only, or hidden. */
fun subtitleBottomPaddingDp(controlsVisible: Boolean, hasSeekBar: Boolean): Int = when {
    !controlsVisible -> 24
    hasSeekBar -> 112
    else -> 64
}

/** Drop older speech until the actual renderer can display the latest words. */
internal fun captionTailToFit(text: String, fits: (String) -> Boolean): String {
    var candidate = text
    while (candidate.isNotEmpty() && !fits(candidate)) {
        val space = candidate.indexOf(' ')
        candidate = candidate.drop(if (space >= 0) space + 1 else 1)
    }
    return candidate
}

/** Text of the user's subtitle file over the picture: white on a translucent box, centred at the bottom. */
@Composable
fun SubtitleOverlay(text: String?, controlsVisible: Boolean, hasSeekBar: Boolean, modifier: Modifier = Modifier, maxLines: Int = 3) {
    if (text.isNullOrEmpty()) return
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val style = LocalTextStyle.current.copy(fontSize = subtitleFontSizeSp(maxHeight.value).sp, textAlign = TextAlign.Center)
        val measurer = rememberTextMeasurer()
        val availableWidth = with(density) { (maxWidth - 68.dp).roundToPx().coerceAtLeast(1) }
        val visible = remember(text, availableWidth, style, maxLines) {
            if (maxLines == 2) captionTailToFit(text) { candidate ->
                !measurer.measure(candidate, style = style, maxLines = 2,
                    constraints = Constraints(maxWidth = availableWidth)).hasVisualOverflow
            } else text
        }
        Text(
            text = visible,
            style = style,
            color = Color.White,
            fontSize = subtitleFontSizeSp(maxHeight.value).sp,
            textAlign = TextAlign.Center,
            maxLines = maxLines,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = subtitleBottomPaddingDp(controlsVisible, hasSeekBar).dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
