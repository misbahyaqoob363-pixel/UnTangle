package com.untangle.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.domain.parser.ChatMetrics
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ParticipantBadgeAvatar
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme
import kotlin.math.roundToInt

@Composable
fun CompareScreen(record: SavedAnalysisRecord?) {
    val colors = TangleTheme.colors
    if (record == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No active analysis loaded.", color = colors.textSecondary)
        }
        return
    }

    val stats = record.report.stats
    val supportA = record.report.personAProfile.traitEvaluations.firstOrNull { it.traitKey == "emotional_support" }
    val supportB = record.report.personBProfile.traitEvaluations.firstOrNull { it.traitKey == "emotional_support" }

    fun levelScore(lvl: String?): Double = when (lvl) {
        "pervasive" -> 90.0
        "recurring" -> 75.0
        "occasional" -> 55.0
        else -> 35.0
    }

    val compareRows = listOf(
        Triple("Initiates Chats", stats.initiationA, stats.initiationB),
        Triple("Listening & Responsiveness", (100.0 - stats.unansweredRateA).coerceIn(10.0, 100.0), (100.0 - stats.unansweredRateB).coerceIn(10.0, 100.0)),
        Triple("Message Effort", stats.shareA, stats.shareB),
        Triple("Emotional Support", levelScore(supportA?.level), levelScore(supportB?.level))
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            BrutalCard(backgroundColor = colors.pastelPurple) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeMascot(role = MascotRole.HAPPY, size = 82.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        BrutalPill(text = "🥊 TALE OF THE TAPE", backgroundColor = colors.surface, contentColor = colors.textPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Effort, initiation & listening — side by side.",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }

        // VS Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    BrutalPill(text = "You", backgroundColor = colors.purple, contentColor = Color.White)
                    Spacer(modifier = Modifier.height(6.dp))
                    ParticipantBadgeAvatar(initials = record.personA, backgroundColor = colors.yellow, size = 62.dp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(record.personA, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.yellow)
                        .border(2.5.dp, colors.border, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("VS", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = Color(0xFF0F0E17))
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    BrutalPill(text = "Them", backgroundColor = colors.pink, contentColor = Color.White)
                    Spacer(modifier = Modifier.height(6.dp))
                    ParticipantBadgeAvatar(initials = record.personB, backgroundColor = colors.pastelCyan, size = 62.dp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(record.personB, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                }
            }
        }

        // Split Bars Card
        item {
            BrutalCard(backgroundColor = colors.surface) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    compareRows.forEach { (label, valA, valB) ->
                        val total = (valA + valB).takeIf { it > 0.0 } ?: 100.0
                        val pctA = ((valA / total) * 100.0).roundToInt().coerceIn(5, 95)
                        val pctB = 100 - pctA

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "$pctA%",
                                    fontWeight = FontWeight.ExtraBold,
                                    color = colors.purple,
                                    modifier = Modifier.width(40.dp)
                                )
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(16.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .border(2.dp, colors.border, RoundedCornerShape(999.dp))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .weight(pctA.toFloat())
                                            .background(colors.purple)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .weight(pctB.toFloat())
                                            .background(colors.pink)
                                    )
                                }
                                Text(
                                    text = "$pctB%",
                                    fontWeight = FontWeight.ExtraBold,
                                    color = colors.pink,
                                    modifier = Modifier.width(40.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Detailed deterministic latency & messaging stats
        item {
            BrutalCard(backgroundColor = colors.pastelYellow) {
                Text(
                    text = "Pacing & Engagement Breakdown",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                StatPairRow("Median Reply Latency", ChatMetrics.formatDelayMinutes(stats.medianReplyDelayA), ChatMetrics.formatDelayMinutes(stats.medianReplyDelayB))
                StatPairRow("Avg Reply Delay", ChatMetrics.formatDelayMinutes(stats.avgReplyDelayA), ChatMetrics.formatDelayMinutes(stats.avgReplyDelayB))
                StatPairRow("Double Texts (<=10m)", "${stats.doubleTextA}", "${stats.doubleTextB}")
                StatPairRow("Unanswered Rate (12h+)", "${stats.unansweredRateA}%", "${stats.unansweredRateB}%")
                StatPairRow("Questions Asked", "${stats.questionCountA}", "${stats.questionCountB}")
                StatPairRow("Apologies / Repair", "${stats.apologyCountA}", "${stats.apologyCountB}")
                StatPairRow("Late-Night Msgs", "${stats.lateNightA}%", "${stats.lateNightB}%")
            }
        }
    }
}

@Composable
private fun StatPairRow(label: String, aVal: String, bVal: String) {
    val colors = TangleTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1.4f))
        Text(text = aVal, style = MaterialTheme.typography.titleMedium, color = colors.purple, modifier = Modifier.weight(0.8f))
        Text(text = bVal, style = MaterialTheme.typography.titleMedium, color = colors.pink, modifier = Modifier.weight(0.8f))
    }
}
