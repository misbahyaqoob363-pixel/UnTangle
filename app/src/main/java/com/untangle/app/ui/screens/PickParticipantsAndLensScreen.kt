package com.untangle.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.untangle.app.domain.model.ParsedChatResult
import com.untangle.app.domain.model.RelationshipLens
import com.untangle.app.ui.components.BrutalButton
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalIconButton
import com.untangle.app.ui.components.BrutalInput
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ParticipantBadgeAvatar
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PickParticipantsAndLensScreen(
    filename: String,
    parsedChat: ParsedChatResult?,
    selectedPersonA: String,
    selectedPersonB: String,
    selectedLensId: String,
    lenses: List<RelationshipLens>,
    duration: String,
    contextNote: String,
    isSharedFromWhatsApp: Boolean,
    errorText: String?,
    onSelectPersonA: (String) -> Unit,
    onSelectPersonB: (String) -> Unit,
    onSwapParticipants: () -> Unit,
    onSelectLens: (String) -> Unit,
    onDurationChange: (String) -> Unit,
    onContextNoteChange: (String) -> Unit,
    onStartAnalysis: () -> Unit
) {
    val colors = TangleTheme.colors

    if (parsedChat == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No chat loaded yet.", color = colors.textSecondary)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            BrutalCard(backgroundColor = colors.pastelYellow) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThemeMascot(role = MascotRole.WELCOME, size = 86.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        BrutalPill(
                            text = if (isSharedFromWhatsApp) "📲 SHARED FROM WHATSAPP" else "STEP 2 • PICK YOUR LENS",
                            backgroundColor = colors.surface,
                            contentColor = colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Who's who in this chat?",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "$filename • ${parsedChat.messages.size} messages (${parsedChat.formatDetected})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }

        // Clear 1-tap "Who are YOU in this chat?" selector
        item {
            BrutalCard(backgroundColor = colors.surface) {
                Text(
                    text = "Who are YOU in this chat?",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    parsedChat.participants.take(8).forEach { p ->
                        val isMe = p == selectedPersonA
                        BrutalPill(
                            text = if (isMe) "✓ I am $p" else "I am $p",
                            backgroundColor = if (isMe) colors.pink else colors.surfaceElevated,
                            contentColor = if (isMe) Color.White else colors.textPrimary,
                            onClick = { onSelectPersonA(p) }
                        )
                    }
                }
            }
        }

        // Side-by-side You vs Them cards + swap button (tap either card to pick who you are)
        item {
            var showYouMenu by remember { mutableStateOf(false) }
            var showThemMenu by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    BrutalCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showYouMenu = true },
                        backgroundColor = colors.pastelPink,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrutalPill(text = "YOU (A) ▾", backgroundColor = Color(0xFF0F0E17), contentColor = Color.White)
                            Spacer(modifier = Modifier.height(8.dp))
                            ParticipantBadgeAvatar(
                                initials = selectedPersonA.ifBlank { "A" },
                                backgroundColor = colors.yellow,
                                size = 52.dp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = selectedPersonA.ifBlank { "Tap to select" },
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "${parsedChat.messageCountsByParticipant[selectedPersonA] ?: 0} msgs • Tap to change",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showYouMenu,
                        onDismissRequest = { showYouMenu = false },
                        modifier = Modifier.background(colors.surface)
                    ) {
                        parsedChat.participants.forEach { p ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "$p (${parsedChat.messageCountsByParticipant[p] ?: 0})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.textPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (p == selectedPersonA) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.purple)
                                        }
                                    }
                                },
                                onClick = {
                                    if (p == selectedPersonB) onSwapParticipants() else onSelectPersonA(p)
                                    showYouMenu = false
                                }
                            )
                        }
                    }
                }

                BrutalIconButton(
                    icon = Icons.Rounded.SwapHoriz,
                    contentDescription = "Swap You and Them",
                    onClick = onSwapParticipants,
                    backgroundColor = colors.yellow,
                    tint = Color(0xFF0F0E17),
                    size = 42.dp
                )

                Box(modifier = Modifier.weight(1f)) {
                    BrutalCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showThemMenu = true },
                        backgroundColor = colors.pastelPurple,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BrutalPill(text = "THEM (B) ▾", backgroundColor = colors.purple, contentColor = Color.White)
                            Spacer(modifier = Modifier.height(8.dp))
                            ParticipantBadgeAvatar(
                                initials = selectedPersonB.ifBlank { "B" },
                                backgroundColor = colors.pastelCyan,
                                size = 52.dp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = selectedPersonB.ifBlank { "Tap to select" },
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "${parsedChat.messageCountsByParticipant[selectedPersonB] ?: 0} msgs • Tap to change",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showThemMenu,
                        onDismissRequest = { showThemMenu = false },
                        modifier = Modifier.background(colors.surface)
                    ) {
                        parsedChat.participants.forEach { p ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "$p (${parsedChat.messageCountsByParticipant[p] ?: 0})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.textPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (p == selectedPersonB) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.purple)
                                        }
                                    }
                                },
                                onClick = {
                                    if (p == selectedPersonA) onSwapParticipants() else onSelectPersonB(p)
                                    showThemMenu = false
                                }
                            )
                        }
                    }
                }
            }
        }

        if (parsedChat.participants.size > 2) {
            item {
                BrutalCard(backgroundColor = colors.surface) {
                    Text(
                        text = "Detected Group Participants (Tap to assign You / Them)",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        parsedChat.participants.forEach { p ->
                            val isA = p == selectedPersonA
                            val isB = p == selectedPersonB
                            BrutalPill(
                                text = "$p (${parsedChat.messageCountsByParticipant[p] ?: 0})",
                                backgroundColor = when {
                                    isA -> colors.pink
                                    isB -> colors.purple
                                    else -> colors.surfaceElevated
                                },
                                contentColor = if (isA || isB) (if (colors.isDark) Color(0xFF0F0E17) else Color.White) else colors.textPrimary,
                                onClick = {
                                    if (!isA) onSelectPersonA(p) else onSelectPersonB(p)
                                }
                            )
                        }
                    }
                }
            }
        }

        // 8 Relationship Lenses Dropdown
        item {
            var lensMenuExpanded by remember { mutableStateOf(false) }
            val activeLens = lenses.firstOrNull { it.id == selectedLensId } ?: lenses.firstOrNull()

            BrutalCard(backgroundColor = colors.surface) {
                Text(
                    text = "Relationship Lens",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))

                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.pastelPurple)
                            .border(
                                width = 2.5.dp,
                                color = colors.purple,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { lensMenuExpanded = true }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = activeLens?.emoji ?: "✨", fontSize = 24.sp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = activeLens?.label ?: "Select Relationship Lens",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = if (lensMenuExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Choose relationship lens",
                            tint = colors.textPrimary
                        )
                    }

                    DropdownMenu(
                        expanded = lensMenuExpanded,
                        onDismissRequest = { lensMenuExpanded = false },
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .background(colors.surface)
                    ) {
                        lenses.forEach { lens ->
                            val selected = lens.id == selectedLensId
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(text = lens.emoji, fontSize = 20.sp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = lens.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = colors.textPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (selected) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "Selected",
                                                tint = colors.purple
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    onSelectLens(lens.id)
                                    lensMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // Optional duration & user context note
        item {
            BrutalCard(backgroundColor = colors.surface) {
                Text(
                    text = "Optional Context Note",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                BrutalInput(
                    value = duration,
                    onValueChange = onDurationChange,
                    placeholder = "Duration (e.g. 8 months, 3 years)"
                )
                Spacer(modifier = Modifier.height(10.dp))
                BrutalInput(
                    value = contextNote,
                    onValueChange = onContextNoteChange,
                    placeholder = "Anything we should know? (e.g. exam week stress, long-distance)",
                    singleLine = false,
                    minLines = 3
                )
            }
        }

        if (!errorText.isNullOrBlank()) {
            item {
                BrutalCard(backgroundColor = colors.pastelPink) {
                    Text(text = errorText, color = colors.danger, fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            BrutalButton(
                text = "Start Relationship Analysis →",
                onClick = onStartAnalysis,
                containerColor = colors.purple,
                contentColor = Color.White
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
