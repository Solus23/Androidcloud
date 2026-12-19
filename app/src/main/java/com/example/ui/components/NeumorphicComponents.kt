package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.NexusTheme

@Composable
fun NeumorphicCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    offset: Dp = 5.dp,
    blurRadius: Dp = 12.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = NexusTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.985f else 1f,
        animationSpec = spring(stiffness = 500f),
        label = "neu_card_scale"
    )
    val shape = RoundedCornerShape(cornerRadius)

    val baseModifier = modifier
        .let { if (testTag != null) it.testTag(testTag) else it }
        .scale(scale)
        .neumorphicRaised(
            colors = colors,
            cornerRadius = cornerRadius,
            offset = if (pressed && onClick != null) 2.dp else offset,
            blurRadius = if (pressed && onClick != null) 6.dp else blurRadius
        )
        .clip(shape)
        .let {
            if (onClick != null) {
                it.clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = colors.accentPrimary.copy(alpha = 0.2f)),
                    role = Role.Button,
                    onClick = onClick
                )
            } else {
                it
            }
        }
        .padding(contentPadding)

    Column(modifier = baseModifier, content = content)
}

@Composable
fun NeumorphicWell(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = NexusTheme.colors
    Column(
        modifier = modifier
            .neumorphicInset(colors = colors, cornerRadius = cornerRadius)
            .clip(RoundedCornerShape(cornerRadius))
            .padding(contentPadding),
        content = content
    )
}

enum class NeuButtonTone { NEUTRAL, PRIMARY, SUCCESS, WARNING, DANGER }

@Composable
fun NeumorphicButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: NeuButtonTone = NeuButtonTone.NEUTRAL,
    enabled: Boolean = true,
    testTag: String? = null
) {
    val colors = NexusTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = spring(stiffness = 600f),
        label = "neu_btn_scale"
    )
    val shape = RoundedCornerShape(16.dp)

    val (bgColor, contentColor) = when (tone) {
        NeuButtonTone.PRIMARY -> colors.accentPrimary to Color.White
        NeuButtonTone.SUCCESS -> colors.accentSuccess to Color.White
        NeuButtonTone.WARNING -> colors.accentWarning to Color.White
        NeuButtonTone.DANGER -> colors.accentDanger to Color.White
        NeuButtonTone.NEUTRAL -> colors.surfaceElevated to colors.inkPrimary
    }

    val effectiveModifier = modifier
        .let { if (testTag != null) it.testTag(testTag) else it }
        .minimumInteractiveComponentSize()
        .defaultMinSize(minHeight = 48.dp)
        .scale(scale)
        .then(
            if (pressed && enabled && tone == NeuButtonTone.NEUTRAL) {
                Modifier.neumorphicInset(colors = colors, cornerRadius = 16.dp, depth = 3.dp)
            } else {
                Modifier.neumorphicRaised(
                    colors = colors,
                    cornerRadius = 16.dp,
                    offset = if (enabled) 4.dp else 2.dp,
                    blurRadius = if (enabled) 10.dp else 5.dp,
                    surfaceColor = if (enabled) bgColor else colors.surfaceRecessed,
                    showRim = tone == NeuButtonTone.NEUTRAL
                )
            }
        )
        .clip(shape)
        .background(
            when {
                !enabled -> colors.surfaceRecessed
                tone != NeuButtonTone.NEUTRAL -> bgColor
                else -> Color.Transparent
            }
        )
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(color = if (tone == NeuButtonTone.NEUTRAL) colors.accentPrimary else Color.White),
            role = Role.Button,
            onClick = onClick
        )
        .padding(horizontal = 16.dp, vertical = 12.dp)

    Row(
        modifier = effectiveModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) contentColor else colors.inkMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) contentColor else colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun NeumorphicIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    isActive: Boolean = false,
    testTag: String? = null
) {
    val colors = NexusTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .let { if (testTag != null) it.testTag(testTag) else it }
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .then(
                if (pressed || isActive) {
                    Modifier.neumorphicInset(colors = colors, cornerRadius = 24.dp, depth = 3.dp)
                } else {
                    Modifier.neumorphicRaised(colors = colors, cornerRadius = 24.dp, offset = 3.dp, blurRadius = 8.dp)
                }
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = colors.accentPrimary.copy(alpha = 0.2f)),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: if (isActive) colors.accentPrimary else colors.inkPrimary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    tone: NeuButtonTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null
) {
    val colors = NexusTheme.colors
    val (bg, fg) = when (tone) {
        NeuButtonTone.PRIMARY -> colors.badgePrimaryBg to colors.accentPrimary
        NeuButtonTone.SUCCESS -> colors.badgeSuccessBg to colors.accentSuccess
        NeuButtonTone.WARNING -> colors.badgeWarningBg to colors.accentWarning
        NeuButtonTone.DANGER -> colors.badgeDangerBg to colors.accentDanger
        NeuButtonTone.NEUTRAL -> colors.surfaceRecessed to colors.inkSecondary
    }

    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .let {
                if (onClick != null) {
                    it.minimumInteractiveComponentSize().clickable(onClick = onClick)
                } else it
            }
            .clip(shape)
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        } else {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun NeumorphicTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    isError: Boolean = false,
    supportingText: String? = null,
    monospace: Boolean = false,
    testTag: String? = null
) {
    val colors = NexusTheme.colors
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = if (isError) colors.accentDanger else colors.inkSecondary
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .neumorphicInset(colors = colors, cornerRadius = 14.dp, depth = 3.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    style = if (monospace) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                    color = colors.inkMuted
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                minLines = minLines,
                maxLines = maxLines,
                textStyle = (if (monospace) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium)
                    .copy(color = colors.inkPrimary),
                cursorBrush = SolidColor(colors.accentPrimary),
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (testTag != null) it.testTag(testTag) else it }
            )
        }
        if (supportingText != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) colors.accentDanger else colors.inkMuted
            )
        }
    }
}

@Composable
fun NeumorphicProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = NexusTheme.colors.accentPrimary,
    height: Dp = 10.dp
) {
    val colors = NexusTheme.colors
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .neumorphicInset(colors = colors, cornerRadius = height / 2, depth = 2.dp)
            .clip(RoundedCornerShape(height / 2))
            .padding(1.5.dp)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(height / 2))
                    .background(
                        Brush.horizontalGradient(
                            listOf(color, color.copy(alpha = 0.8f))
                        )
                    )
            )
        }
    }
}

@Composable
fun NeumorphicSegmentedTabs(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "seg_tab"
) {
    val colors = NexusTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .neumorphicInset(colors = colors, cornerRadius = 16.dp, depth = 3.dp)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, title ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .height(40.dp)
                    .testTag("${testTagPrefix}_$index")
                    .then(
                        if (selected) {
                            Modifier.neumorphicRaised(
                                colors = colors,
                                cornerRadius = 12.dp,
                                offset = 2.dp,
                                blurRadius = 6.dp
                            )
                        } else Modifier
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        role = Role.Tab,
                        onClick = { onSelect(index) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.accentPrimary else colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = NexusTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.inkPrimary
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}
