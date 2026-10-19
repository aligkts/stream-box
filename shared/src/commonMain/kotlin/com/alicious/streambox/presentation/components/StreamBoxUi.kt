package com.alicious.streambox.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.presentation.theme.StreamBoxColors

@Composable
fun StreamBoxPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable RowScope.() -> Unit)? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = StreamBoxColors.Teal,
            contentColor = StreamBoxColors.Bg,
            disabledContainerColor = StreamBoxColors.Surface3,
            disabledContentColor = StreamBoxColors.Muted,
        ),
    ) {
        if (leading != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = leading,
            )
            Spacer(modifier = Modifier.size(4.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = StreamBoxColors.Bg,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun StreamBoxGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = StreamBoxColors.Teal,
            disabledContentColor = StreamBoxColors.Muted,
        ),
        border = BorderStroke(1.5.dp, StreamBoxColors.TealDim2),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = StreamBoxColors.Teal,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun StreamBoxBackButton(
    onClick: () -> Unit,
    tint: Color = StreamBoxColors.Teal,
) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = null,
            tint = tint,
        )
    }
}

@Composable
fun SegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface2, RoundedCornerShape(14.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) StreamBoxColors.Teal else Color.Transparent)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) StreamBoxColors.Bg else StreamBoxColors.Sub,
                )
            }
        }
    }
}

@Composable
fun PageIndicators(
    count: Int,
    selected: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            Box(
                modifier = Modifier
                    .size(if (index == selected) 8.dp else 6.dp)
                    .background(
                        color = if (index == selected) StreamBoxColors.Teal else StreamBoxColors.Surface4,
                        shape = CircleShape,
                    ),
            )
        }
    }
}

@Composable
fun SourceBadge(type: SourceType, mediaServerKind: MediaServerKind? = null) {
    val label = when (type) {
        SourceType.M3U -> "M3U"
        SourceType.XTREAM -> "XTREAM"
        SourceType.MEDIA_SERVER -> mediaServerKind?.name ?: "SERVER"
    }
    Text(
        text = label,
        modifier = Modifier
            .background(StreamBoxColors.TealDim, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = StreamBoxColors.Teal,
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
fun EmptyStateBlock(
    title: String,
    body: String,
    cta: String? = null,
    onCta: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(StreamBoxColors.Surface2),
            contentAlignment = Alignment.Center,
        ) {
            WaveMark(size = 36.dp)
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = StreamBoxColors.Text,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = StreamBoxColors.Sub,
            textAlign = TextAlign.Center,
        )
        if (cta != null && onCta != null) {
            Spacer(modifier = Modifier.height(20.dp))
            StreamBoxPrimaryButton(text = cta, onClick = onCta)
        }
    }
}

enum class MainTab { Home, Favorites, Cast, Settings }

@Composable
fun BottomNavBar(
    active: MainTab,
    onHome: () -> Unit,
    onFavorites: () -> Unit,
    onSettings: () -> Unit,
    homeLabel: String,
    favoritesLabel: String,
    settingsLabel: String,
    /** Null hides the Cast tab (platforms without a cast receiver). */
    onCast: (() -> Unit)? = null,
    castLabel: String = "",
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Bg2)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        NavItem(Icons.Filled.Home, homeLabel, active == MainTab.Home, onHome)
        NavItem(Icons.Filled.Favorite, favoritesLabel, active == MainTab.Favorites, onFavorites)
        onCast?.let { NavItem(Icons.Filled.Cast, castLabel, active == MainTab.Cast, it) }
        NavItem(Icons.Filled.Settings, settingsLabel, active == MainTab.Settings, onSettings)
    }
}

@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val color = if (selected) StreamBoxColors.Teal else StreamBoxColors.Muted
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
