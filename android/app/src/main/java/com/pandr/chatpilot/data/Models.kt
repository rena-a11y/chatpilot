package com.pandr.chatpilot.data

import kotlinx.serialization.Serializable

@Serializable
data class Conversation(
    val id: String,
    val platform: String, // "messenger" | "instagram"
    val pageId: String,
    val userId: String,
    val userName: String? = null,
    val lastMessageText: String? = null,
    val lastMessageAt: Long,
    val lastInboundAt: Long? = null,
    val lastHumanAt: Long? = null,
    val unread: Int = 0,
    val botPaused: Boolean = false,
    val needsHuman: Boolean = false,
) {
    val displayName: String get() = userName ?: "Customer …${userId.takeLast(4)}"
}

@Serializable
data class ChatMessage(
    val id: Long,
    val conversationId: String,
    val direction: String, // "in" | "out"
    val sender: String, // "customer" | "human" | "auto_rule" | "ai_agent"
    val text: String,
    val createdAt: Long,
)

@Serializable
data class Rule(
    val id: Long? = null,
    val name: String = "",
    val matchType: String = "contains", // contains | exact | starts_with | regex | first_message
    val pattern: String = "",
    val response: String = "",
    val platform: String = "all", // all | messenger | instagram
    val enabled: Boolean = true,
    val priority: Int = 0,
)

@Serializable
data class BusinessHours(
    val enabled: Boolean = false,
    val timezone: String = "Asia/Manila",
    val start: String = "09:00",
    val end: String = "18:00",
    val days: List<Int> = listOf(1, 2, 3, 4, 5),
)

@Serializable
data class BotSettings(
    val autoRulesEnabled: Boolean = true,
    val agentMode: String = "when_away", // off | when_away | always
    val moderatorStatus: String = "auto", // auto | online | away
    val heartbeatTimeoutMinutes: Int = 10,
    val businessHours: BusinessHours = BusinessHours(),
    val agentReplyDelaySeconds: Int = 20,
    val humanGraceMinutes: Int = 15,
    val businessName: String = "",
    val businessInfo: String = "",
    val agentInstructions: String = "",
    val aiDisclosure: String = "",
    val handoffMessage: String = "",
)

@Serializable
data class Presence(
    val status: String,
    val available: Boolean,
    val lastHeartbeatAt: Long = 0,
)

@Serializable
data class ConnectedPage(
    val id: String,
    val platform: String,
    val name: String,
    val hasToken: Boolean = true,
)

@Serializable
data class PageInput(
    val id: String,
    val platform: String,
    val name: String,
    val accessToken: String,
)

@Serializable
data class ChatSummary(
    val summary: String,
    val customerIntent: String,
    val sentiment: String,
    val keyPoints: List<String> = emptyList(),
    val actionItems: List<String> = emptyList(),
)

@Serializable
data class Suggestions(val suggestions: List<String>)

@Serializable
data class SendRequest(val text: String)

@Serializable
data class SuggestRequest(val hint: String? = null)

@Serializable
data class BotPauseRequest(val paused: Boolean)

@Serializable
data class PresenceRequest(val status: String)

@Serializable
data class ApiErrorBody(val error: String)
