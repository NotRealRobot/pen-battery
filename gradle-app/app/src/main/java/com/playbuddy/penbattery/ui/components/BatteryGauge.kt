package com.playbuddy.penbattery.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.playbuddy.penbattery.R
import com.playbuddy.penbattery.ui.theme.EnergyColors
import com.playbuddy.penbattery.ui.theme.LocalPenBatteryPalette

/**
 * Percentage meter built on the official M3 Expressive circular wavy indicator.
 * No custom battery outline is drawn: track geometry, stroke caps and wave proportions
 * stay owned by Material 3.
 */
@Composable
fun BatteryGauge(
    percentage: Int,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPenBatteryPalette.current
    val hasReading = percentage in 0..100
    val target = if (hasReading) percentage / 100f else 0f
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
        label = "battery percentage",
    )
    val energy = if (hasReading) energyColor(percentage, palette.energy) else MaterialTheme.colorScheme.outline
    val track = if (hasReading) energy.copy(alpha = 0.18f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val label = stringResource(R.string.chip_level)
    val state = if (hasReading) "$percentage%" else stringResource(R.string.no_record)
    val strokeWidth = with(LocalDensity.current) { 12.dp.toPx() }
    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

    CircularWavyProgressIndicator(
        progress = { animated },
        modifier = modifier.clearAndSetSemantics {
            contentDescription = label
            stateDescription = state
        },
        color = energy,
        trackColor = track,
        stroke = stroke,
        trackStroke = stroke,
        gapSize = 10.dp,
        amplitude = { progress ->
            if (progress > 0.1f && progress < 0.95f) 0.28f else 0f
        },
        wavelength = 28.dp,
        waveSpeed = 28.dp,
    )
}

fun energyColor(percentage: Int, colors: EnergyColors): Color {
    val value = percentage.coerceIn(0, 100)
    return when {
        value <= 15 -> lerp(colors.critical, colors.low, value / 15f)
        value <= 35 -> lerp(colors.low, colors.fair, (value - 15) / 20f)
        value <= 60 -> lerp(colors.fair, colors.good, (value - 35) / 25f)
        else -> lerp(colors.good, colors.full, (value - 60) / 40f)
    }
}
