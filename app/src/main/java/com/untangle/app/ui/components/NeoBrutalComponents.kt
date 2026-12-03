package com.untangle.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.untangle.app.R
import com.untangle.app.domain.model.TimelinePoint
import com.untangle.app.ui.theme.TangleTheme
import kotlin.math.roundToInt

enum class MascotRole {
    WELCOME, SIGNIN, SIGNUP, ADVISOR, ANALYZING, HAPPY, WORRIED, THINKING, MAGNIFIER, DUO
}

@Composable
fun DottedCanvasBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = TangleTheme.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val spacing = 16.dp.toPx()
            val radius = 1.2.dp.toPx()
            var x = spacing / 2f
            while (x < size.width) {
                var y = spacing / 2f
                while (y < size.height) {
                    drawCircle(
                        color = colors.dotColor,
                        radius = radius,
                        center = Offset(x, y)
                    )
                    y += spacing
                }
                x += spacing
            }
        }
        content()
    }
}

@Composable
fun BrutalCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = TangleTheme.colors.surface,
    borderColor: Color = TangleTheme.colors.border,
    shadowColor: Color = TangleTheme.colors.shadow,
    cornerRadius: Dp = 18.dp,
    borderWidth: Dp = 2.5.dp,
    shadowOffset: Dp = 4.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressOffset = if (onClick != null && isPressed) shadowOffset / 2 else 0.dp

    Box(modifier = modifier) {
        // Hard neo-brutalist offset shadow
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = shadowOffset, y = shadowOffset)
                .clip(shape)
                .background(shadowColor)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(x = pressOffset, y = pressOffset)
                .clip(shape)
                .background(backgroundColor)
                .border(borderWidth, borderColor, shape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun BrutalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = TangleTheme.colors.purple,
    contentColor: Color = Color.White,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    cornerRadius: Dp = 999.dp,
    shadowOffset: Dp = 4.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
) {
    val colors = TangleTheme.colors
    val effectiveContentColor = if (colors.isDark && containerColor == colors.purple && contentColor == Color.White) {
        Color(0xFF0F0E17)
    } else {
        contentColor
    }
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val offset = if (isPressed && enabled) 2.dp else 0.dp

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = shadowOffset, y = shadowOffset)
                .clip(shape)
                .background(if (enabled) colors.shadow else colors.border.copy(alpha = 0.4f))
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(x = offset, y = offset)
                .clip(shape)
                .background(if (enabled) containerColor else containerColor.copy(alpha = 0.55f))
                .border(2.5.dp, colors.border, shape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
                .padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = effectiveContentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = effectiveContentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BrutalPill(
    text: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = TangleTheme.colors.yellow,
    contentColor: Color = Color(0xFF0F0E17),
    tiltDegrees: Float = 0f,
    maxLines: Int = 1,
    onClick: (() -> Unit)? = null
) {
    val colors = TangleTheme.colors
    val shape = RoundedCornerShape(if (maxLines > 1) 16.dp else 999.dp)
    Box(
        modifier = modifier
            .rotate(tiltDegrees)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .clip(shape)
                .background(colors.shadow)
        )
        Box(
            modifier = Modifier
                .clip(shape)
                .background(backgroundColor)
                .border(2.dp, colors.border, shape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BrutalInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    errorText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val colors = TangleTheme.colors
    val shape = RoundedCornerShape(if (singleLine) 999.dp else 16.dp)
    val borderCol = if (!errorText.isNullOrBlank()) colors.danger else colors.border

    Column(modifier = modifier) {
        Box {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .offset(x = 2.5.dp, y = 2.5.dp)
                    .clip(shape)
                    .background(colors.shadow)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.surface)
                    .border(2.dp, borderCol, shape)
                    .padding(horizontal = 14.dp, vertical = if (singleLine) 12.dp else 12.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary.copy(alpha = 0.7f)
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = singleLine,
                        minLines = minLines,
                        visualTransformation = visualTransformation,
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        cursorBrush = SolidColor(colors.purple),
                        textStyle = LocalTextStyle.current.copy(
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (trailingContent != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    trailingContent()
                }
            }
        }
        if (!errorText.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = errorText,
                style = MaterialTheme.typography.labelSmall,
                color = colors.danger,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}

@Composable
fun BrutalIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backgroundColor: Color = TangleTheme.colors.surface,
    tint: Color = TangleTheme.colors.textPrimary,
    size: Dp = 40.dp
) {
    val colors = TangleTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.5.dp, y = 2.5.dp)
                .clip(shape)
                .background(colors.shadow)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .background(backgroundColor)
                .border(2.dp, colors.border, shape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
fun ThemeMascot(
    role: MascotRole,
    size: Dp,
    modifier: Modifier = Modifier,
    bounce: Boolean = false
) {
    val isDark = TangleTheme.colors.isDark
    @DrawableRes val resId = when (role) {
        MascotRole.WELCOME -> if (isDark) R.drawable.mascot_dark_welcome else R.drawable.mascot_light_welcome
        MascotRole.SIGNIN -> if (isDark) R.drawable.mascot_dark_signin else R.drawable.mascot_light_signin
        MascotRole.SIGNUP -> if (isDark) R.drawable.mascot_dark_signin else R.drawable.mascot_light_signup
        MascotRole.ADVISOR -> if (isDark) R.drawable.mascot_dark_advisor else R.drawable.mascot_light_advisor
        MascotRole.ANALYZING -> if (isDark) R.drawable.mascot_dark_welcome else R.drawable.mascot_light_welcome
        MascotRole.HAPPY -> if (isDark) R.drawable.mascot_dark_happy else R.drawable.mascot_light_happy
        MascotRole.WORRIED -> if (isDark) R.drawable.mascot_dark_worried else R.drawable.mascot_light_worried
        MascotRole.THINKING -> if (isDark) R.drawable.mascot_dark_thinking else R.drawable.mascot_light_thinking
        MascotRole.MAGNIFIER -> if (isDark) R.drawable.mascot_dark_magnifier else R.drawable.mascot_light_advisor
        MascotRole.DUO -> R.drawable.mascot_duo
    }

    val yOffsetPx = if (bounce) {
        val transition = rememberInfiniteTransition(label = "mascotBounce")
        val anim by transition.animateFloat(
            initialValue = -8f,
            targetValue = 8f,
            animationSpec = infiniteRepeatable(
                animation = tween(750, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "y"
        )
        anim
    } else 0f

    Image(
        painter = painterResource(id = resId),
        contentDescription = "UnTangle Mascot",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .offset { IntOffset(0, yOffsetPx.roundToInt()) }
    )
}

@Composable
fun HealthScoreRing(
    score: Int,
    size: Dp = 88.dp,
    strokeWidth: Dp = 9.dp
) {
    val colors = TangleTheme.colors
    val clamped = score.coerceIn(0, 100)
    val animatedSweep by animateFloatAsState(
        targetValue = (clamped / 100f) * 360f,
        animationSpec = tween(750),
        label = "healthSweep"
    )
    val ringColor = when {
        clamped >= 70 -> colors.mint
        clamped >= 45 -> colors.yellow
        else -> colors.coral
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surface)
            .border(2.5.dp, colors.border, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size - 16.dp)) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = colors.border.copy(alpha = 0.16f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(listOf(ringColor, colors.purple, ringColor)),
                startAngle = -90f,
                sweepAngle = animatedSweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$clamped",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.textPrimary
            )
            Text(
                text = "/100",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textSecondary
            )
        }
    }
}

@Composable
fun ConflictTimelineChart(
    points: List<TimelinePoint>,
    modifier: Modifier = Modifier
) {
    val colors = TangleTheme.colors
    if (points.isEmpty()) return

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            points.take(12).forEach { pt ->
                val frac = (pt.frictionScore / 100f).coerceIn(0.12f, 1f)
                val barCol = when {
                    pt.frictionScore >= 55 -> colors.coral
                    pt.frictionScore >= 30 -> colors.yellow
                    else -> colors.mint
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize(),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((64 * frac).dp)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .background(barCol)
                            .border(
                                1.5.dp,
                                colors.border,
                                RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
                            )
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = points.first().bucket,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            Text(
                text = points.last().bucket,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
    }
}

@Composable
fun TangleTopBar(
    title: String,
    subtitle: String? = null,
    showBack: Boolean = false,
    onBack: () -> Unit = {},
    isDarkMode: Boolean,
    onToggleTheme: () -> Unit,
    showPdfAction: Boolean = false,
    onExportPdf: () -> Unit = {},
    showSettingsAction: Boolean = true,
    onOpenSettings: () -> Unit = {}
) {
    val colors = TangleTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background.copy(alpha = 0.96f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBack) {
            BrutalIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onBack
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showPdfAction) {
                BrutalIconButton(
                    icon = Icons.Rounded.PictureAsPdf,
                    contentDescription = "Export PDF",
                    onClick = onExportPdf,
                    backgroundColor = colors.pastelMint,
                    tint = if (isDarkMode) colors.mint else Color(0xFF0F0E17)
                )
            }
            BrutalIconButton(
                icon = if (isDarkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = "Toggle Theme",
                onClick = onToggleTheme,
                backgroundColor = colors.pastelYellow,
                tint = if (isDarkMode) colors.yellow else Color(0xFF0F0E17)
            )
            if (showSettingsAction) {
                BrutalIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings
                )
            }
        }
    }
}

enum class AnalysisTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    DASHBOARD("Summary", Icons.Rounded.Dashboard),
    FLAGS("Flags", Icons.Rounded.Flag),
    COMPARE("Compare", Icons.Rounded.Balance),
    PLAN("Plan", Icons.Rounded.Checklist),
    ADVISOR("Advisor", Icons.Rounded.AutoAwesome)
}

@Composable
fun TangleBottomNav(
    currentTab: AnalysisTab,
    hasActiveAnalysis: Boolean,
    onSelectTab: (AnalysisTab) -> Unit
) {
    val colors = TangleTheme.colors
    val tabs = if (hasActiveAnalysis) {
        listOf(
            AnalysisTab.DASHBOARD,
            AnalysisTab.FLAGS,
            AnalysisTab.COMPARE,
            AnalysisTab.PLAN,
            AnalysisTab.ADVISOR
        )
    } else {
        listOf(AnalysisTab.HOME, AnalysisTab.ADVISOR)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface)
            .border(2.dp, colors.border)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { tab ->
            val selected = tab == currentTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) colors.yellow else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(2.dp, colors.border, RoundedCornerShape(12.dp))
                        else Modifier
                    )
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (selected) Color(0xFF0F0E17) else colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = tab.label,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (selected) Color(0xFF0F0E17) else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun ParticipantBadgeAvatar(
    initials: String,
    backgroundColor: Color,
    size: Dp = 44.dp
) {
    val colors = TangleTheme.colors
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(2.5.dp, colors.border, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials.take(2).uppercase(),
            fontWeight = FontWeight.ExtraBold,
            fontSize = (size.value * 0.36f).sp,
            color = Color(0xFF0F0E17)
        )
    }
}
