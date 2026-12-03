package com.untangle.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.domain.model.DefaultLenses
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalIconButton
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@Composable
fun HomeScreen(
    userName: String,
    savedAnalyses: List<SavedAnalysisRecord>,
    importError: String?,
    onFilePicked: (android.net.Uri) -> Unit,
    onLoadSampleChat: () -> Unit,
    onOpenSavedAnalysis: (SavedAnalysisRecord) -> Unit,
    onDeleteSavedAnalysis: (String) -> Unit
) {
    val colors = TangleTheme.colors
    val context = LocalContext.current

    val docLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onFilePicked(uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            BrutalCard(backgroundColor = colors.pastelPurple) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        BrutalPill(
                            text = "🕵️‍♀️ DROP THE CHAT",
                            backgroundColor = colors.yellow,
                            tiltDegrees = -2f
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Hey ${userName.substringBefore(" ")}!",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Import a WhatsApp .txt or .csv export to uncover patterns, tone & effort balance.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    ThemeMascot(role = MascotRole.SIGNIN, size = 104.dp)
                }

                Spacer(modifier = Modifier.height(14.dp))

                BrutalButton(
                    text = "Import WhatsApp Chat (.txt / .csv)",
                    leadingIcon = Icons.Rounded.FileUpload,
                    onClick = {
                        docLauncher.launch(arrayOf("text/plain", "text/csv", "text/comma-separated-values", "*/*"))
                    },
                    containerColor = colors.coral,
                    contentColor = Color.White
                )

                Spacer(modifier = Modifier.height(10.dp))

                BrutalButton(
                    text = "Try Sample Chat Demo",
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    onClick = onLoadSampleChat,
                    containerColor = colors.surface,
                    contentColor = colors.textPrimary
                )
            }
        }

        if (!importError.isNullOrBlank()) {
            item {
                BrutalCard(backgroundColor = colors.pastelPink) {
                    Text(
                        text = importError,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.danger
                    )
                }
            }
        }

        item {
            BrutalCard(backgroundColor = colors.surface) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.pastelMint)
                            .border(2.dp, colors.border, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = if (colors.isDark) colors.mint else Color(0xFF0F0E17)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Direct WhatsApp Share Ready",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "In WhatsApp: Chat → ⋮ → More → Export chat → Share → UnTangle",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Saved Analyses (${savedAnalyses.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
            }
        }

        if (savedAnalyses.isEmpty()) {
            item {
                BrutalCard(backgroundColor = colors.pastelYellow) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ThemeMascot(role = MascotRole.HAPPY, size = 76.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "No saved reports yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "Upload a WhatsApp export or tap Try Sample Chat Demo above to generate your first report.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        } else {
            items(savedAnalyses, key = { it.id }) { record ->
                val lens = DefaultLenses.resolve(record.relationshipType)
                val scoreColor = when {
                    record.healthScore >= 70 -> colors.mint
                    record.healthScore >= 45 -> colors.yellow
                    else -> colors.coral
                }
                BrutalCard(
                    backgroundColor = colors.surface,
                    onClick = { onOpenSavedAnalysis(record) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BrutalPill(
                                    text = "${lens.emoji} ${lens.shortLabel}",
                                    backgroundColor = colors.pastelPurple,
                                    contentColor = colors.textPrimary
                                )
                                BrutalPill(
                                    text = "${record.healthScore}/100",
                                    backgroundColor = scoreColor,
                                    contentColor = Color(0xFF0F0E17)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${record.personA} & ${record.personB}",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = record.headlineVerdict,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        BrutalIconButton(
                            icon = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete analysis",
                            onClick = { onDeleteSavedAnalysis(record.id) },
                            backgroundColor = colors.pastelPink,
                            tint = if (colors.isDark) colors.danger else Color(0xFF0F0E17),
                            size = 36.dp
                        )
                    }
                }
            }
        }
    }
}
