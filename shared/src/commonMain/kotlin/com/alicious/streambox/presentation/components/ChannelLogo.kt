package com.alicious.streambox.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.alicious.streambox.presentation.theme.StreamBoxColors

@Composable
fun ChannelLogo(
    logoUrl: String?,
    channelName: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(StreamBoxColors.Surface2)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val url = usableLogoUrl(logoUrl)
        // A logo that is still loading or fails to load must not leave an empty box.
        var imageLoaded by remember(url) { mutableStateOf(false) }
        if (showsInitial(hasUrl = url != null, imageLoaded = imageLoaded)) {
            Text(
                text = channelInitial(channelName),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = StreamBoxColors.Teal,
            )
        }
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = channelName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { imageLoaded = true },
                onError = { imageLoaded = false },
            )
        }
    }
}

internal fun channelInitial(channelName: String): String =
    channelName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "·"

internal fun usableLogoUrl(logoUrl: String?): String? =
    logoUrl?.trim()?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
    }

internal fun showsInitial(hasUrl: Boolean, imageLoaded: Boolean): Boolean = !hasUrl || !imageLoaded
