package com.untangle.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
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
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalInput
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

private enum class ReceiptFilter(val label: String) {
    ALL("All"),
    YOU("You"),
    THEM("Them"),
    PROTECTIVE("Protective / Benign"),
    CRITICAL("Critical / Friction")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageReceiptsScreen(record: SavedAnalysisRecord?) {
    val colors = TangleTheme.colors
    if (record == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No active analysis loaded.", color = colors.textSecondary)
        }
        return
    }

    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ReceiptFilter.ALL) }

    val allFindings = remember(record) {
        BehaviorTaxonomy.extractToneAndIntentFindings(record.report)
    }

    val filtered = remember(allFindings, searchQuery, activeFilter) {
        allFindings.filter { item ->
            val matchesFilter = when (activeFilter) {
                ReceiptFilter.ALL -> true
                ReceiptFilter.YOU -> item.speaker.equals(record.personA, ignoreCase = true)
                ReceiptFilter.THEM -> item.speaker.equals(record.personB, ignoreCase = true)
                ReceiptFilter.PROTECTIVE -> item.isProtectiveOrBenign
                ReceiptFilter.CRITICAL -> item.isHostileOrAbusive
            }
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                item.quote.lowercase().contains(q) ||
                item.speaker.lowercase().contains(q) ||
                item.tone.lowercase().contains(q) ||
                item.reasonBehindBehavior.lowercase().contains(q) ||
                item.classificationLabel.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            BrutalCard(backgroundColor = colors.pastelYellow) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeMascot(role = MascotRole.MAGNIFIER, size = 76.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        BrutalPill(text = "🔍 VERIFIED RECEIPTS", backgroundColor = colors.surface, contentColor = colors.textPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Every quote is verified verbatim against your uploaded transcript.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }

        item {
            BrutalInput(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search quotes, speaker, tone or intent...",
                leadingIcon = Icons.Rounded.Search
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReceiptFilter.entries.forEach { filter ->
                    val selected = filter == activeFilter
                    val label = when (filter) {
                        ReceiptFilter.YOU -> record.personA
                        ReceiptFilter.THEM -> record.personB
                        else -> filter.label
                    }
                    BrutalPill(
                        text = label,
                        backgroundColor = if (selected) colors.purple else colors.surface,
                        contentColor = if (selected) Color.White else colors.textPrimary,
                        onClick = { activeFilter = filter }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                BrutalCard(backgroundColor = colors.surface) {
                    Text(
                        text = "No verified receipts match this filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                }
            }
        } else {
            items(filtered) { item ->
                val isYou = item.speaker.equals(record.personA, ignoreCase = true)
                BrutalCard(backgroundColor = colors.surface) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrutalPill(
                            text = "${item.speaker} • ${item.classificationLabel}",
                            backgroundColor = if (isYou) colors.pastelPink else colors.pastelPurple,
                            contentColor = colors.textPrimary
                        )
                        if (item.timestamp.isNotBlank()) {
                            Text(
                                text = item.timestamp,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceElevated)
                            .border(2.dp, colors.border, RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "“${item.quote}”",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            fontStyle = FontStyle.Italic,
                            color = colors.textPrimary
                        )
                        if (item.translation.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Translation: ${item.translation}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Speaker Tone: ${item.tone}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.purple
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Reason Behind Behavior: ${item.reasonBehindBehavior}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary
                    )
                    if (item.innocentAlternative.isNotBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "Alternative Reading: ${item.innocentAlternative}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}
