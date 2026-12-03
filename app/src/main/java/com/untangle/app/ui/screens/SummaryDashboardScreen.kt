package com.untangle.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.DefaultLenses
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.ConflictTimelineChart
import com.untangle.app.ui.components.HealthScoreRing
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@Composable
fun SummaryDashboardScreen(
    record: SavedAnalysisRecord?,
    onOpenFlags: () -> Unit,
    onOpenAdvisor: () -> Unit,
    onExportPdf: () -> Unit,
    onGoHome: () -> Unit
) {
    val colors = TangleTheme.colors

    if (record == null) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ThemeMascot(role = MascotRole.THINKING, size = 120.dp)
            Spacer(modifier = Modifier.height(12.dp))
            Text("No Active Analysis Loaded", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(12.dp))
            BrutalButton(
                text = "Import a Chat",
                onClick = onGoHome,
                modifier = Modifier.fillMaxWidth(0.6f),
                containerColor = colors.coral
            )
        }
        return
    }

    val report = record.report
    val lens = DefaultLenses.resolve(record.relationshipType)
    val score = report.overallIndicativeScore.coerceIn(0, 100)
    val scoreLabel = when {
        score >= 70 -> "Strong"
        score >= 50 -> "Moderate"
        else -> "Needs Focus"
    }
    val scoreBg = when {
        score >= 70 -> colors.mint
        score >= 50 -> colors.yellow
        else -> colors.coral
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Score Hero Card
        item {
            BrutalCard(backgroundColor = colors.pastelYellow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BrutalPill(
                                text = "${lens.emoji} ${lens.shortLabel.uppercase()}",
                                backgroundColor = colors.surface,
                                contentColor = colors.textPrimary
                            )
                            BrutalPill(
                                text = scoreLabel,
                                backgroundColor = scoreBg,
                                contentColor = Color(0xFF0F0E17)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${record.personA} & ${record.personB}",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary
                        )
                        Text(
                            text = if (report.isOfflinePreview) {
                                "On-device deterministic preview • ${report.stats.totalMessages} verified messages"
                            } else {
                                "Synthesized across ${report.stats.totalMessages} verified messages"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    HealthScoreRing(score = score)
                }
            }
        }

        // 2. Lens Alignment Notice (if applicable)
        report.lensAlignment?.let { fit ->
            if (!fit.isFit && fit.score < 50) {
                item {
                    BrutalCard(backgroundColor = colors.pastelPink) {
                        BrutalPill(
                            text = "LENS ALIGNMENT NOTICE (${fit.score}/100)",
                            backgroundColor = colors.yellow,
                            contentColor = Color(0xFF0F0E17)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "This conversation aligns more closely with ${BehaviorTaxonomy.humanizeLabel(fit.suggestedLens)}: ${fit.rationale}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }

        // 3. Headline Verdict + Mascot
        item {
            BrutalCard(backgroundColor = colors.pastelPurple) {
                BrutalPill(
                    text = when {
                        score >= 75 -> "💚 Green Flag Energy"
                        score >= 50 -> "🫠 Mixed Signals"
                        else -> "🚩 Needs Attention"
                    },
                    backgroundColor = colors.surface,
                    contentColor = colors.textPrimary,
                    tiltDegrees = -1.5f
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeMascot(
                        role = if (score >= 70) MascotRole.HAPPY else if (score >= 50) MascotRole.ADVISOR else MascotRole.WORRIED,
                        size = 86.dp
                    )
                    Text(
                        text = report.headlineVerdict.ifBlank { report.summary },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Risk Screen notice if moderate or high
        if (report.riskScreen.level.lowercase() in listOf("moderate", "high")) {
            item {
                BrutalCard(backgroundColor = colors.pastelPink) {
                    BrutalPill(
                        text = "SAFETY & RISK SCREEN: ${report.riskScreen.level.uppercase()}",
                        backgroundColor = colors.danger,
                        contentColor = Color.White
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = report.riskScreen.safetyNotice.ifBlank {
                            report.riskScreen.reasons.joinToString(" • ")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary
                    )
                }
            }
        }

        // 5. Relationship Dynamics Cards
        item {
            Text(
                text = "Relationship Dynamics",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
        }

        val dynamicsList = listOf(
            "Initiation Dynamic" to report.dynamics.initiationDynamic,
            "Pursue / Withdraw" to report.dynamics.pursueWithdrawDynamic,
            "Effort & Power Balance" to report.dynamics.effortAndPowerBalance,
            "Escalation Cycle" to report.dynamics.escalationCycle
        ).filter { it.second.isNotBlank() }

        items(dynamicsList.size) { idx ->
            val (heading, text) = dynamicsList[idx]
            val cardBg = when (idx % 4) {
                0 -> colors.surface
                1 -> colors.pastelCyan
                2 -> colors.pastelMint
                else -> colors.pastelYellow
            }
            BrutalCard(backgroundColor = cardBg) {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.purple
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary
                )
            }
        }

        // 6. Lens-Specific Insights
        if (report.lensInsights.isNotEmpty()) {
            item {
                Text(
                    text = lens.insightSectionName.ifBlank { "${lens.label} Insights" },
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
            }
            items(report.lensInsights.size) { idx ->
                val ins = report.lensInsights[idx]
                BrutalCard(backgroundColor = colors.surface) {
                    Text(
                        text = BehaviorTaxonomy.humanizeLabel(ins.title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = ins.observation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                    if (ins.evidenceQuote.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        BrutalPill(
                            text = "“${ins.evidenceQuote.take(90)}”",
                            backgroundColor = colors.pastelYellow,
                            contentColor = colors.textPrimary,
                            maxLines = 2
                        )
                    }
                }
            }
        }

        // 7. Conflict Timeline Chart
        if (report.stats.conflictTimeline.isNotEmpty()) {
            item {
                BrutalCard(backgroundColor = colors.surface) {
                    Text(
                        text = "Friction Intensity Timeline",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = report.dynamics.conflictTimelineSummary.ifBlank { "50-message chronological buckets" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    ConflictTimelineChart(points = report.stats.conflictTimeline)
                }
            }
        }

        // 8. Quick Action Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BrutalButton(
                    text = "Flags & Tone",
                    leadingIcon = Icons.Rounded.Flag,
                    onClick = onOpenFlags,
                    modifier = Modifier.weight(1f),
                    containerColor = colors.yellow,
                    contentColor = Color(0xFF0F0E17)
                )
                BrutalButton(
                    text = "Export PDF",
                    leadingIcon = Icons.Rounded.PictureAsPdf,
                    onClick = onExportPdf,
                    modifier = Modifier.weight(1f),
                    containerColor = colors.mint,
                    contentColor = Color(0xFF0F0E17)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            BrutalButton(
                text = "Ask AI Advisor About This Chat →",
                leadingIcon = Icons.Rounded.AutoAwesome,
                onClick = onOpenAdvisor,
                containerColor = colors.purple,
                contentColor = Color.White
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
