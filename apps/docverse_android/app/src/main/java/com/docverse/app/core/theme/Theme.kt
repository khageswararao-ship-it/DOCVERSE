package com.docverse.app.core.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object DocverseColors {
    val GraphiteBlack = Color(0xFF0B0E14)
    val GraphiteSurface = Color(0xFF121722)
    val GraphiteCard = Color(0xFF171E2E)
    val GraphiteBorder = Color(0xFF28344E)

    val LightBg = Color(0xFFF3F6FC)
    val LightSurface = Color(0xFFFFFFFF)
    val LightCard = Color(0xFFFFFFFF)
    val LightBorder = Color(0xFFDCE4F2)

    val ElectricBlue = Color(0xFF3B82F6)
    val GlowingViolet = Color(0xFF8B5CF6)
    val CyanAccent = Color(0xFF06B6D4)
    val EmeraldOk = Color(0xFF10B981)
    val AmberWarn = Color(0xFFF59E0B)
    val CrimsonDanger = Color(0xFFEF4444)

    val AccentGradient = Brush.linearGradient(
        colors = listOf(ElectricBlue, GlowingViolet)
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = DocverseColors.ElectricBlue,
    onPrimary = Color.White,
    secondary = DocverseColors.GlowingViolet,
    onSecondary = Color.White,
    tertiary = DocverseColors.CyanAccent,
    background = DocverseColors.GraphiteBlack,
    onBackground = Color(0xFFF8FAFC),
    surface = DocverseColors.GraphiteSurface,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = DocverseColors.GraphiteCard,
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = DocverseColors.GraphiteBorder,
    error = DocverseColors.CrimsonDanger
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    secondary = Color(0xFF7C3AED),
    onSecondary = Color.White,
    tertiary = Color(0xFF0891B2),
    background = DocverseColors.LightBg,
    onBackground = Color(0xFF0F172A),
    surface = DocverseColors.LightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEAF0FA),
    onSurfaceVariant = Color(0xFF475569),
    outline = DocverseColors.LightBorder,
    error = Color(0xFFDC2626)
)

@Composable
fun DocverseTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        content = content
    )
}

@Composable
fun DocverseGlassCard(
    modifier: Modifier = Modifier,
    highlightBorder: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = colors.surface.copy(alpha = 0.94f)
        ),
        border = BorderStroke(
            width = if (highlightBorder) 1.25.dp else 1.dp,
            brush = if (highlightBorder) {
                Brush.linearGradient(
                    listOf(
                        DocverseColors.ElectricBlue.copy(alpha = 0.65f),
                        DocverseColors.GlowingViolet.copy(alpha = 0.65f)
                    )
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        colors.outline.copy(alpha = 0.7f),
                        colors.outline.copy(alpha = 0.4f)
                    )
                )
            }
        )
    ) {
        content()
    }
}

@Composable
fun DocverseGradientButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = DocverseColors.ElectricBlue,
            contentColor = Color.White,
            disabledContainerColor = DocverseColors.ElectricBlue.copy(alpha = 0.35f),
            disabledContentColor = Color.White.copy(alpha = 0.6f)
        ),
        content = content
    )
}

@Composable
fun DocverseBackground(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val bgBrush = if (darkTheme) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF07090F),
                Color(0xFF0D121E),
                Color(0xFF0A0D16)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFF4F7FD),
                Color(0xFFEDF2FB),
                Color(0xFFF8FAFC)
            )
        )
    }
    Box(modifier = Modifier.background(bgBrush)) {
        content()
    }
}
