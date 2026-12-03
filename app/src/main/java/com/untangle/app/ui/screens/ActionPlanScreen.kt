package com.untangle.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@Composable
fun ActionPlanScreen(
    record: SavedAnalysisRecord?,
    onToggleStep: (String) -> Unit,
    onExportPdf: () -> Unit
) {
    val colors = TangleTheme.colors
    val context = LocalContext.current

    if (record == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No active analysis loaded.", color = colors.textSecondary)
        }
        return
    }

    val plan = record.report.actionPlan
    val checks = record.actionChecks

    val sections = listOf(
        Triple("For ${record.personA} (You)", "you", plan.personA),
        Triple("For ${record.personB} (Them)", "them", plan.personB),
        Triple("Together", "together", plan.together),
        Triple("Boundary Guidance", "boundary", plan.ifTreatedThisWayGuidance)
    ).filter { it.third.isNotEmpty() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            BrutalCard(backgroundColor = colors.pastelMint) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeMascot(role = MascotRole.HAPPY, size = 82.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        BrutalPill(text = "🚀 GROWTH PROTOCOL", backgroundColor = colors.surface, contentColor = colors.textPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Small moves. Big clarity. Tap any step to check it off.",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }

        sections.forEach { (heading, prefix, itemsList) ->
            item {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
            }
            items(itemsList.size) { idx ->
                val stepText = itemsList[idx]
                val key = "$prefix-$idx"
                val checked = checks[key] == true

                BrutalCard(
                    backgroundColor = if (checked) colors.pastelMint else colors.surface,
                    onClick = { onToggleStep(key) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (checked) colors.mint else colors.yellow)
                                .border(2.5.dp, colors.border, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (checked) "✓" else "${idx + 1}",
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF0F0E17)
                            )
                        }
                        Text(
                            text = stepText,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BrutalButton(
                    text = "Share Plan",
                    leadingIcon = Icons.Rounded.Share,
                    onClick = {
                        val allText = sections.joinToString("\n\n") { (title, _, list) ->
                            "$title:\n" + list.joinToString("\n") { "• $it" }
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "UnTangle Action Plan (${record.personA} & ${record.personB})")
                            putExtra(Intent.EXTRA_TEXT, allText)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Action Plan"))
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = colors.yellow,
                    contentColor = Color(0xFF0F0E17)
                )
                BrutalButton(
                    text = "Export PDF",
                    leadingIcon = Icons.Rounded.PictureAsPdf,
                    onClick = onExportPdf,
                    modifier = Modifier.weight(1f),
                    containerColor = colors.purple,
                    contentColor = Color.White
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
