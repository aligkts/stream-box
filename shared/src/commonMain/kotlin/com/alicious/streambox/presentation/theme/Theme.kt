package com.alicious.streambox.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.Font
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.dm_sans_medium
import com.alicious.streambox.resources.dm_sans_regular
import com.alicious.streambox.resources.dm_sans_semibold

/**
 * Design tokens from Figma Make:
 * https://www.figma.com/make/IqMgKNDuIay0T8LX4glORp/Mobile-UI-Kit-for-StreamBox
 * See docs/DESIGN_TOKENS.md
 */
object StreamBoxColors {
    val Bg = Color(0xFF0B0C0E)
    val Bg2 = Color(0xFF0F1012)
    val Surface = Color(0xFF151719)
    val Surface2 = Color(0xFF1C1F23)
    val Surface3 = Color(0xFF242729)
    val Surface4 = Color(0xFF2C3035)

    val Line = Color(0x0FFFFFFF)
    val Line2 = Color(0x1CFFFFFF)

    val Teal = Color(0xFF00CEC2)
    val TealDim = Color(0x1F00CEC2)
    val TealDim2 = Color(0x3300CEC2)
    val TealGlow = Color(0x4700CEC2)

    val Text = Color(0xFFECEEF2)
    val Sub = Color(0xFF97A0AB)
    val Muted = Color(0xFF62686F)
    val Faint = Color(0xFF3A3F45)

    val Red = Color(0xFFE04B4B)
    val Amber = Color(0xFFD97706)
}

private val StreamBoxDarkColors = darkColorScheme(
    primary = StreamBoxColors.Teal,
    onPrimary = StreamBoxColors.Bg,
    secondary = StreamBoxColors.Surface2,
    onSecondary = StreamBoxColors.Text,
    background = StreamBoxColors.Bg,
    onBackground = StreamBoxColors.Text,
    surface = StreamBoxColors.Surface,
    onSurface = StreamBoxColors.Text,
    onSurfaceVariant = StreamBoxColors.Sub,
    error = StreamBoxColors.Red,
    onError = Color.White,
    outline = StreamBoxColors.Line2,
)

@Composable
private fun streamBoxFontFamily(): FontFamily = FontFamily(
    Font(Res.font.dm_sans_regular, weight = FontWeight.Normal),
    Font(Res.font.dm_sans_medium, weight = FontWeight.Medium),
    Font(Res.font.dm_sans_semibold, weight = FontWeight.SemiBold),
)

@Composable
private fun streamBoxTypography(): Typography {
    val sans = streamBoxFontFamily()
    return Typography(
        displayLarge = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Bold,
            fontSize = 46.sp,
            lineHeight = 48.sp,
            letterSpacing = (-0.8).sp,
            color = StreamBoxColors.Text,
        ),
        displayMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Bold,
            fontSize = 34.sp,
            lineHeight = 38.sp,
            letterSpacing = (-0.6).sp,
            color = StreamBoxColors.Text,
        ),
        headlineMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp,
            color = StreamBoxColors.Text,
        ),
        titleLarge = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp,
            color = StreamBoxColors.Text,
        ),
        titleMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            color = StreamBoxColors.Text,
        ),
        bodyLarge = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            color = StreamBoxColors.Sub,
        ),
        bodyMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = StreamBoxColors.Sub,
        ),
        bodySmall = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            color = StreamBoxColors.Muted,
        ),
        labelLarge = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 0.12.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Normal,
            fontSize = 11.sp,
        ),
    )
}

@Composable
fun StreamBoxTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = StreamBoxDarkColors,
        typography = streamBoxTypography(),
        content = content,
    )
}
