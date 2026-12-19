package com.example.ui.components

import android.graphics.BlurMaskFilter
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.NeumorphicColors

/**
 * Draws a raised (extruded) Neumorphic Soft UI surface with dual directional soft shadows
 * compatible across Android API 24–37 using BlurMaskFilter.
 */
fun Modifier.neumorphicRaised(
    colors: NeumorphicColors,
    cornerRadius: Dp = 20.dp,
    offset: Dp = 5.dp,
    blurRadius: Dp = 12.dp,
    surfaceColor: Color = colors.surfaceElevated,
    showRim: Boolean = true
): Modifier = this.drawBehind {
    val radiusPx = cornerRadius.toPx()
    val offsetPx = offset.toPx()
    val blurPx = blurRadius.toPx().coerceAtLeast(1f)

    drawIntoCanvas { canvas ->
        val lightPaint = Paint().apply {
            isAntiAlias = true
            asFrameworkPaint().apply {
                color = colors.shadowLight.toArgb()
                maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
            }
        }
        val darkPaint = Paint().apply {
            isAntiAlias = true
            asFrameworkPaint().apply {
                color = colors.shadowDark.toArgb()
                maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
            }
        }

        // Top-left specular highlight
        canvas.drawRoundRect(
            left = -offsetPx,
            top = -offsetPx,
            right = size.width - offsetPx,
            bottom = size.height - offsetPx,
            radiusX = radiusPx,
            radiusY = radiusPx,
            paint = lightPaint
        )

        // Bottom-right ambient shadow
        canvas.drawRoundRect(
            left = offsetPx,
            top = offsetPx,
            right = size.width + offsetPx,
            bottom = size.height + offsetPx,
            radiusX = radiusPx,
            radiusY = radiusPx,
            paint = darkPaint
        )
    }

    // Matte subtle tonal gradient face
    val faceBrush = Brush.linearGradient(
        colors = listOf(
            surfaceColor,
            colors.base
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    drawRoundRect(
        brush = faceBrush,
        cornerRadius = CornerRadius(radiusPx, radiusPx)
    )

    if (showRim) {
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    colors.rimBorder,
                    Color.Transparent,
                    colors.shadowDark.copy(alpha = 0.2f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            ),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

/**
 * Draws a recessed (pressed/inset) Neumorphic Soft UI well for telemetry fields,
 * inputs, progress tracks, and segmented control backgrounds.
 */
fun Modifier.neumorphicInset(
    colors: NeumorphicColors,
    cornerRadius: Dp = 16.dp,
    depth: Dp = 4.dp,
    fillColor: Color = colors.surfaceRecessed
): Modifier = this.drawWithContent {
    val radiusPx = cornerRadius.toPx()
    val depthPx = depth.toPx()
    val cr = CornerRadius(radiusPx, radiusPx)

    val path = Path().apply {
        addRoundRect(RoundRect(0f, 0f, size.width, size.height, cr))
    }

    drawRoundRect(color = fillColor, cornerRadius = cr)

    clipPath(path) {
        // Top & left inner cast shadow
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(colors.shadowDark.copy(alpha = if (colors.isDark) 0.7f else 0.55f), Color.Transparent),
                startY = 0f,
                endY = depthPx * 2.4f
            ),
            size = Size(size.width, depthPx * 2.4f)
        )
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(colors.shadowDark.copy(alpha = if (colors.isDark) 0.65f else 0.45f), Color.Transparent),
                startX = 0f,
                endX = depthPx * 2.4f
            ),
            size = Size(depthPx * 2.4f, size.height)
        )

        // Bottom & right inner specular rim
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, colors.shadowLight.copy(alpha = if (colors.isDark) 0.35f else 0.85f)),
                startY = size.height - depthPx * 2f,
                endY = size.height
            ),
            topLeft = Offset(0f, size.height - depthPx * 2f),
            size = Size(size.width, depthPx * 2f)
        )
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, colors.shadowLight.copy(alpha = if (colors.isDark) 0.28f else 0.75f)),
                startX = size.width - depthPx * 2f,
                endX = size.width
            ),
            topLeft = Offset(size.width - depthPx * 2f, 0f),
            size = Size(depthPx * 2f, size.height)
        )
    }

    drawRoundRect(
        color = colors.shadowDark.copy(alpha = if (colors.isDark) 0.38f else 0.22f),
        cornerRadius = cr,
        style = Stroke(width = 0.8.dp.toPx())
    )

    drawContent()
}
