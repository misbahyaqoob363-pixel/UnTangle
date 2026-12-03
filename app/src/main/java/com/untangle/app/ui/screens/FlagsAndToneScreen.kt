package com.untangle.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.domain.model.BehaviorFlagItem
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.FlagSeverity
import com.untangle.app.domain.model.ToneIntentFinding
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@Composable
fun FlagsAndToneScreen(
    record: SavedAnalysisRecord?,
    onExportPdf: () -> Unit
) {
    val colors = TangleTheme.colors
    if (record == null) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("No active analysis loaded.", color = colors.textSecondary)
        }
        return
    }

    val (greenFlags, watchFlags, redFlags) = BehaviorTaxonomy.extractTopFlags(record.report, perCategoryLimit = 3)
    val toneFindings = BehaviorTaxonomy.extractToneAndIntentFindings(record.report).take(3)
    val hiddenList = record.report.hiddenBehaviors

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (hiddenList.isNotEmpty()) {
            item {
                FlagSectionHeader(
                    title = "Hidden & Contextual Behaviours · ${hiddenList.size}",
                    subtitle = "Disguised intent & counter-evidence (tap any card to inspect exchange)",
                    mascotRole = MascotRole.THINKING
                )
            }
            items(hiddenList) { hidden ->
                HiddenBehaviorCard(item = hidden)
            }
        }

        // Section: Green Flags (Top 3 Main)
        item {
            FlagSectionHeader(
                title = "Top Green Flags · ${greenFlags.size}",
                subtitle = "Strongest healthy & protective patterns",
                mascotRole = MascotRole.HAPPY
            )
        }
        if (greenFlags.isEmpty()) {
            item { EmptyFlagNotice("None strongly observed in this conversation.") }
        } else {
            items(greenFlags) { flag ->
                FlagCard(flag = flag)
            }
        }

        // Section: Watch Out (Top 3 Main)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            FlagSectionHeader(
                title = "Top Watch Out · ${watchFlags.size}",
                subtitle = "Main friction patterns across the chat",
                mascotRole = MascotRole.WORRIED
            )
        }
        if (watchFlags.isEmpty()) {
            item { EmptyFlagNotice("None strongly observed in this conversation.") }
        } else {
            items(watchFlags) { flag ->
                FlagCard(flag = flag)
            }
        }

        // Section: Red Flags (Top 3 Main)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            FlagSectionHeader(
                title = "Top Red Flags · ${redFlags.size}",
                subtitle = "Highest-impact toxic or coercive signals",
                mascotRole = MascotRole.THINKING
            )
        }
        if (redFlags.isEmpty()) {
            item { EmptyFlagNotice("None strongly observed in this conversation.") }
        } else {
            items(redFlags) { flag ->
                FlagCard(flag = flag)
            }
        }

        // Section: Top Context-Aware Tone & Intent Findings
        if (toneFindings.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                BrutalCard(backgroundColor = colors.pastelPurple) {
                    Text(
                        text = "Key Tone & Intent Context · ${toneFindings.size}",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                }
            }
            items(toneFindings) { finding ->
                ToneFindingCard(finding = finding)
            }
        }

        item {
            BrutalButton(
                text = "Export Matching PDF Report",
                leadingIcon = Icons.Rounded.PictureAsPdf,
                onClick = onExportPdf,
                containerColor = colors.mint,
                contentColor = Color(0xFF0F0E17)
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun FlagSectionHeader(
    title: String,
    subtitle: String,
    mascotRole: MascotRole
) {
    val colors = TangleTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
        ThemeMascot(role = mascotRole, size = 58.dp)
    }
}

@Composable
private fun EmptyFlagNotice(text: String) {
    val colors = TangleTheme.colors
    BrutalCard(backgroundColor = colors.surface) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )
    }
}

@Composable
private fun FlagCard(flag: BehaviorFlagItem) {
    val colors = TangleTheme.colors
    val (badgeText, badgeBg, badgeTextCol) = when (flag.severity) {
        FlagSeverity.GREEN -> Triple("GREEN FLAG", colors.mint, Color(0xFF0F0E17))
        FlagSeverity.WATCH -> Triple("WATCH OUT", colors.yellow, Color(0xFF0F0E17))
        FlagSeverity.RED -> Triple("RED FLAG", colors.coral, Color.White)
    }

    var expanded by remember { mutableStateOf(false) }
    BrutalCard(
        backgroundColor = colors.surface,
        onClick = { expanded = !expanded }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrutalPill(text = badgeText, backgroundColor = badgeBg, contentColor = badgeTextCol)
            Text(
                text = flag.speaker,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = flag.title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = flag.description,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )
        if (flag.receiptQuote.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceElevated)
                    .border(2.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(10.dp)
            ) {
                Text(
                    text = "QUOTED MESSAGE",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "“${flag.receiptQuote}”",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    fontStyle = FontStyle.Italic,
                    color = colors.textPrimary
                )
            }
        }
        if (flag.innocentAlternative.isNotBlank() || flag.reasonBehindBehavior.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (expanded) "Hide context & alternative ↑" else "Inspect context & alternative ↓",
                style = MaterialTheme.typography.labelSmall,
                color = colors.purple
            )
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (flag.reasonBehindBehavior.isNotBlank()) {
                        Text(
                            text = "Context: ${flag.reasonBehindBehavior}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary
                        )
                    }
                    if (flag.innocentAlternative.isNotBlank()) {
                        Text(
                            text = "Counter-reading: ${flag.innocentAlternative}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HiddenBehaviorCard(item: com.untangle.app.domain.model.HiddenBehaviorFinding) {
    val colors = TangleTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val (sevBg, sevText) = when (item.severity.lowercase()) {
        "healthy" -> colors.mint to Color(0xFF0F0E17)
        "high" -> colors.coral to Color.White
        else -> colors.yellow to Color(0xFF0F0E17)
    }

    BrutalCard(
        backgroundColor = colors.surface,
        onClick = { expanded = !expanded }
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BrutalPill(text = item.speaker, backgroundColor = colors.pastelPurple, contentColor = colors.textPrimary)
            BrutalPill(text = item.severity.uppercase(), backgroundColor = sevBg, contentColor = sevText)
            BrutalPill(text = "Conf: ${item.confidence}", backgroundColor = colors.surfaceElevated, contentColor = colors.textPrimary)
            if (item.recurrenceCount > 1) {
                BrutalPill(text = "${item.recurrenceCount}x ${item.recurrenceLabel}", backgroundColor = colors.pastelCyan, contentColor = colors.textPrimary)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = item.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        if (item.explanation.isNotBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(text = item.explanation, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
        if (item.quote.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.pastelYellow)
                    .border(1.5.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(9.dp)
            ) {
                Text(
                    text = "“${item.quote}”",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (expanded) "Hide exchange & counter-evidence ↑" else "Inspect exchange & counter-evidence ↓",
            style = MaterialTheme.typography.labelSmall,
            color = colors.purple
        )
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceElevated)
                    .border(1.5.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.surroundingExchange.isNotEmpty()) {
                    Text(text = "SURROUNDING EXCHANGE", style = MaterialTheme.typography.labelSmall, color = colors.purple)
                    item.surroundingExchange.forEach { line ->
                        Text(text = line, style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                    }
                }
                if (item.counterEvidence.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(text = "COUNTER-EVIDENCE", style = MaterialTheme.typography.labelSmall, color = colors.mint)
                    item.counterEvidence.forEach { ce ->
                        Text(text = "• $ce", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToneFindingCard(finding: ToneIntentFinding) {
    val colors = TangleTheme.colors
    val isHostile = finding.isHostileOrAbusive
    val pillBg = if (isHostile) colors.coral else colors.mint
    val pillTextCol = if (isHostile) Color.White else Color(0xFF0F0E17)
    val prefix = if (isHostile) "CRITICAL / HOSTILE" else "PROTECTIVE / BENIGN"

    BrutalCard(backgroundColor = colors.surface) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrutalPill(
                text = "$prefix • ${finding.classificationLabel}",
                backgroundColor = pillBg,
                contentColor = pillTextCol
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Speaker: ${finding.speaker} • ${(finding.confidence * 100).toInt()}% conf",
                style = MaterialTheme.typography.labelSmall,
                color = colors.purple
            )
            Text(
                text = "Tone: ${finding.tone}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
        if (finding.behaviors.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Behaviors: ${finding.behaviors.joinToString(", ") { BehaviorTaxonomy.humanizeLabel(it) }}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Reason Behind Behavior: ${finding.reasonBehindBehavior}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary
        )
        if (finding.innocentAlternative.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Benign Alternative: ${finding.innocentAlternative}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        val quoteLabelCol = if (colors.isDark) colors.yellow else Color(0xFF7A5600)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.pastelYellow)
                .border(2.dp, colors.border, RoundedCornerShape(12.dp))
                .padding(10.dp)
        ) {
            Text(
                text = "VERBATIM QUOTE${if (finding.messageIndex > 0) " • #${finding.messageIndex}" else ""}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = quoteLabelCol
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "“${finding.quote}”",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            if (finding.translation.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Translation: ${finding.translation}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }
    }
}
