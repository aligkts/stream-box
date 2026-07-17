package com.alicious.streambox.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alicious.streambox.presentation.theme.StreamBoxColors

@Composable
fun WaveMark(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    color: Color = StreamBoxColors.Teal,
) {
    Canvas(modifier = modifier.size(size)) {
        val bars = listOf(2f, 5f, 9f, 13f, 16f, 13f, 9f, 5f, 2f)
        val gap = size.toPx() * 0.06f
        val barWidth = (size.toPx() - gap * (bars.size - 1)) / bars.size
        val maxH = size.toPx() * 0.72f
        bars.forEachIndexed { index, h ->
            val barHeight = maxH * (h / 16f)
            val x = index * (barWidth + gap)
            val y = (size.toPx() - barHeight) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
fun WaveMarkBadge(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(
                color = StreamBoxColors.Surface2,
                shape = RoundedCornerShape(18.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        WaveMark(size = size * 0.55f)
    }
}
