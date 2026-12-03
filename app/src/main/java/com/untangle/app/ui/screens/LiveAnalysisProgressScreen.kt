package com.untangle.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@Composable
fun LiveAnalysisProgressScreen(
    percent: Int,
    stageMessage: String,
    errorMessage: String?,
    onRetryRemote: () -> Unit,
    onRunOfflinePreview: () -> Unit
) {
    val colors = TangleTheme.colors
    val steps = listOf(
        "Reading Chats",
        "Detecting Patterns",
        "Synthesizing Insights"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        BrutalPill(
            text = if (errorMessage == null) "LIVE INVESTIGATION" else "CONNECTION CHECK",
            backgroundColor = if (errorMessage == null) colors.mint else colors.pastelPink,
            contentColor = if (errorMessage == null) Color(0xFF0F0E17) else colors.textPrimary
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = if (errorMessage == null) "Analyzing your connection..." else "Analysis Interrupted",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = errorMessage ?: stageMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = if (errorMessage == null) colors.textSecondary else colors.danger,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(22.dp))

        ThemeMascot(
            role = if (errorMessage == null) MascotRole.ANALYZING else MascotRole.WORRIED,
            size = 180.dp,
            bounce = errorMessage == null
        )

        Spacer(modifier = Modifier.height(22.dp))

        BrutalCard(backgroundColor = colors.surface) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                steps.forEachIndexed { idx, label ->
                    val threshold = (idx + 1) * 33
                    val done = percent >= threshold
                    val active = !done && percent >= idx * 33
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        done -> colors.mint
                                        active -> colors.purple
                                        else -> colors.surfaceElevated
                                    }
                                )
                                .border(2.5.dp, colors.border, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (done) "✓" else "${idx + 1}",
                                fontWeight = FontWeight.ExtraBold,
                                color = when {
                                    done -> Color(0xFF0F0E17)
                                    active -> if (colors.isDark) Color(0xFF0F0E17) else Color.White
                                    else -> colors.textPrimary
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) colors.textPrimary else colors.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.surfaceElevated)
                    .border(2.dp, colors.border, RoundedCornerShape(999.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((percent.coerceIn(5, 100) / 100f))
                        .height(12.dp)
                        .background(colors.purple)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Progress Status",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                BrutalPill(
                    text = "${percent.coerceIn(0, 100)}% Complete",
                    backgroundColor = colors.yellow,
                    contentColor = Color(0xFF0F0E17)
                )
            }
        }

        if (errorMessage != null) {
            Spacer(modifier = Modifier.height(16.dp))
            BrutalButton(
                text = "Retry AI Server",
                leadingIcon = Icons.Rounded.Refresh,
                onClick = onRetryRemote,
                containerColor = colors.purple,
                contentColor = Color.White
            )
            Spacer(modifier = Modifier.height(10.dp))
            BrutalButton(
                text = "Run On-Device Preview Analysis",
                leadingIcon = Icons.Rounded.Bolt,
                onClick = onRunOfflinePreview,
                containerColor = colors.mint,
                contentColor = Color(0xFF0F0E17)
            )
        }
    }
}
