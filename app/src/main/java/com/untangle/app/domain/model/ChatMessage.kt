package com.untangle.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ChatMessage(
    val index: Int,
    val timestamp: String = "",
    val speaker: String,
    val text: String
)

data class ParsedChatResult(
    val messages: List<ChatMessage>,
    val participants: List<String>,
    val messageCountsByParticipant: Map<String, Int>,
    val formatDetected: String
) {
    val previewMessages: List<ChatMessage>
        get() = messages.take(30)
}
