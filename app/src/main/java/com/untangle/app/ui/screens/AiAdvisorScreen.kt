package com.untangle.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.untangle.app.data.repository.SavedAnalysisRecord
import com.untangle.app.domain.model.AdvisorChatMessage
import com.untangle.app.ui.components.BrutalCard
import com.untangle.app.ui.components.BrutalIconButton
import com.untangle.app.ui.components.BrutalInput
import com.untangle.app.ui.components.BrutalPill
import com.untangle.app.ui.components.MascotRole
import com.untangle.app.ui.components.ThemeMascot
import com.untangle.app.ui.theme.TangleTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiAdvisorScreen(
    activeRecord: SavedAnalysisRecord?,
    savedAnalyses: List<SavedAnalysisRecord>,
    messages: List<AdvisorChatMessage>,
    isTyping: Boolean,
    onSelectAnalysis: (SavedAnalysisRecord) -> Unit,
    onAskQuestion: (String) -> Unit,
    onClearThread: () -> Unit
) {
    val colors = TangleTheme.colors
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, isTyping) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    if (activeRecord == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            ThemeMascot(role = MascotRole.ADVISOR, size = 140.dp)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Load an Analysis First",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Import a WhatsApp chat or try the sample chat on Home so the AI Advisor can ground its advice in your receipts.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // Header card
        BrutalCard(
            backgroundColor = colors.pastelPurple,
            contentPadding = PaddingValues(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    ThemeMascot(role = MascotRole.ADVISOR, size = 48.dp)
                    Column {
                        Text(
                            text = "AI Relationship Advisor",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Grounded in ${activeRecord.personA} & ${activeRecord.personB}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                BrutalIconButton(
                    icon = Icons.Rounded.DeleteSweep,
                    contentDescription = "Clear thread",
                    onClick = onClearThread,
                    backgroundColor = colors.surface,
                    tint = colors.textPrimary,
                    size = 36.dp
                )
            }

            if (savedAnalyses.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    savedAnalyses.take(4).forEach { rec ->
                        val selected = rec.id == activeRecord.id
                        BrutalPill(
                            text = "${rec.personA} & ${rec.personB}",
                            backgroundColor = if (selected) colors.purple else colors.surface,
                            contentColor = if (selected) (if (colors.isDark) Color(0xFF0F0E17) else Color.White) else colors.textPrimary,
                            onClick = { onSelectAnalysis(rec) }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Messages area
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    BrutalCard(backgroundColor = colors.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ThemeMascot(role = MascotRole.ADVISOR, size = 110.dp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Ask Anything About This Chat",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Get evidence-backed Q&A and calm, tactical reply drafts.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    "Should I message first?",
                                    "Why are replies taking longer?",
                                    "Draft a calm boundary reply",
                                    "Was that protective concern or disrespect?"
                                ).forEach { prompt ->
                                    BrutalPill(
                                        text = prompt,
                                        backgroundColor = colors.pastelPurple,
                                        contentColor = colors.textPrimary,
                                        onClick = { onAskQuestion(prompt) }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    val userInk = if (colors.isDark) Color(0xFF0F0E17) else Color.White
                    val quoteLabelCol = if (colors.isDark) colors.yellow else Color(0xFF7A5600)
                    val draftLabelCol = if (colors.isDark) colors.mint else Color(0xFF065F46)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        BrutalCard(
                            modifier = Modifier.fillMaxWidth(if (isUser) 0.84f else 0.94f),
                            backgroundColor = if (isUser) colors.purple else colors.surface,
                            contentPadding = PaddingValues(13.dp)
                        ) {
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isUser) userInk else colors.textPrimary
                            )

                            if (msg.evidence.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.pastelYellow)
                                        .border(1.5.dp, colors.border, RoundedCornerShape(12.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "QUOTED EVIDENCE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = quoteLabelCol
                                    )
                                    msg.evidence.forEach { ev ->
                                        Text(
                                            text = "${ev.speaker}: “${ev.quote}”",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary
                                        )
                                    }
                                }
                            }

                            if (msg.suggestedDraft.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.pastelMint)
                                        .border(1.5.dp, colors.border, RoundedCornerShape(12.dp))
                                        .clickable {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Tactical Reply", msg.suggestedDraft))
                                            Toast.makeText(context, "Reply draft copied", Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "TACTICAL REPLY DRAFT · TAP TO COPY",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = draftLabelCol
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = msg.suggestedDraft,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.textPrimary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    androidx.compose.material3.Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy draft",
                                        tint = colors.textPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            if (msg.followUpQuestion.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                BrutalPill(
                                    text = "Ask next: ${msg.followUpQuestion}",
                                    backgroundColor = colors.yellow,
                                    contentColor = Color(0xFF0F0E17),
                                    maxLines = 3,
                                    onClick = { onAskQuestion(msg.followUpQuestion) }
                                )
                            }
                            if (msg.alternativeExplanations.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Alternative perspective: ${msg.alternativeExplanations.first()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            if (isTyping) {
                item {
                    BrutalCard(
                        backgroundColor = colors.pastelYellow,
                        contentPadding = PaddingValues(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ThemeMascot(role = MascotRole.ADVISOR, size = 38.dp, bounce = true)
                            Text(
                                text = "Analyzing chat evidence...",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val sendQuestion = {
            val q = inputText.trim()
            if (q.isNotEmpty() && !isTyping) {
                inputText = ""
                onAskQuestion(q)
            }
        }

        // Composer row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BrutalInput(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = "Ask anything about this chat...",
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendQuestion() })
            )
            BrutalIconButton(
                icon = Icons.AutoMirrored.Rounded.Send,
                contentDescription = "Send question",
                onClick = sendQuestion,
                backgroundColor = colors.purple,
                tint = if (colors.isDark) Color(0xFF0F0E17) else Color.White,
                size = 46.dp
            )
        }
    }
}
