package com.pandr.chatpilot.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pandr.chatpilot.data.BotPauseRequest
import com.pandr.chatpilot.data.ChatMessage
import com.pandr.chatpilot.data.ChatSummary
import com.pandr.chatpilot.data.Conversation
import com.pandr.chatpilot.data.Repository
import com.pandr.chatpilot.data.SendRequest
import com.pandr.chatpilot.data.SuggestRequest
import com.pandr.chatpilot.ui.clockTime
import com.pandr.chatpilot.ui.rememberRepository
import com.pandr.chatpilot.ui.theme.platformLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatState(
    val conversation: Conversation? = null,
    val messages: List<ChatMessage> = emptyList(),
    val draft: String = "",
    val sending: Boolean = false,
    val suggestions: List<String> = emptyList(),
    val suggesting: Boolean = false,
    val summary: ChatSummary? = null,
    val summarizing: Boolean = false,
    val error: String? = null,
)

class ChatViewModel(private val repo: Repository, private val id: String) : ViewModel() {
    val state = MutableStateFlow(ChatState())

    init {
        viewModelScope.launch {
            runCatching {
                val convo = repo.api().markRead(id)
                state.update { it.copy(conversation = convo) }
            }
        }
    }

    private fun fail(t: Throwable) = state.update { it.copy(error = repo.describe(t)) }

    fun refresh() = viewModelScope.launch {
        try {
            val api = repo.api()
            val messages = api.messages(id)
            var convo = api.conversation(id)
            if (convo.unread > 0) convo = api.markRead(id)
            state.update { it.copy(messages = messages, conversation = convo) }
        } catch (t: Throwable) {
            fail(t)
        }
    }

    fun setDraft(text: String) = state.update { it.copy(draft = text) }

    fun send() = viewModelScope.launch {
        val text = state.value.draft.trim()
        if (text.isEmpty() || state.value.sending) return@launch
        state.update { it.copy(sending = true) }
        try {
            val convo = repo.api().send(id, SendRequest(text))
            state.update { it.copy(draft = "", suggestions = emptyList(), conversation = convo) }
            refresh()
        } catch (t: Throwable) {
            fail(t)
        } finally {
            state.update { it.copy(sending = false) }
        }
    }

    /** Smart chat: asks the AI for reply ideas. Whatever is typed in the box is used as guidance. */
    fun suggest() = viewModelScope.launch {
        state.update { it.copy(suggesting = true, suggestions = emptyList()) }
        try {
            val hint = state.value.draft.trim().ifEmpty { null }
            val result = repo.api().suggest(id, SuggestRequest(hint))
            state.update { it.copy(suggestions = result.suggestions) }
        } catch (t: Throwable) {
            fail(t)
        } finally {
            state.update { it.copy(suggesting = false) }
        }
    }

    fun summarize() = viewModelScope.launch {
        state.update { it.copy(summarizing = true) }
        try {
            val summary = repo.api().summarize(id)
            state.update { it.copy(summary = summary) }
        } catch (t: Throwable) {
            fail(t)
        } finally {
            state.update { it.copy(summarizing = false) }
        }
    }

    fun dismissSummary() = state.update { it.copy(summary = null) }

    fun setBotPaused(paused: Boolean) = viewModelScope.launch {
        try {
            val convo = repo.api().setBotPaused(id, BotPauseRequest(paused))
            state.update { it.copy(conversation = convo) }
        } catch (t: Throwable) {
            fail(t)
        }
    }

    fun clearError() = state.update { it.copy(error = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(conversationId: String, onBack: () -> Unit) {
    val repo = rememberRepository()
    val vm: ChatViewModel = viewModel(key = conversationId) { ChatViewModel(repo, conversationId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val convo = state.conversation

    LaunchedEffect(Unit) {
        while (true) {
            vm.refresh()
            delay(4_000)
        }
    }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            vm.clearError()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text(convo?.displayName ?: "Conversation", maxLines = 1)
                        convo?.let { Text(platformLabel(it.platform), style = MaterialTheme.typography.labelMedium) }
                    }
                },
                actions = {
                    if (state.summarizing) {
                        CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = vm::summarize) { Icon(Icons.Filled.Summarize, "Summarize chat") }
                    }
                    if (convo != null) {
                        IconButton(onClick = { vm.setBotPaused(!convo.botPaused) }) {
                            if (convo.botPaused) Icon(Icons.Filled.SmartToy, "Hand back to bot")
                            else Icon(Icons.Filled.PanTool, "Take over from bot")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(
                Modifier
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                    .padding(8.dp),
            ) {
                if (state.suggesting || state.suggestions.isNotEmpty()) {
                    SuggestionRow(state.suggestions, state.suggesting, onPick = vm::setDraft)
                    Spacer(Modifier.height(8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = vm::suggest, enabled = !state.suggesting) {
                        Icon(Icons.Filled.AutoAwesome, "Suggest replies", tint = MaterialTheme.colorScheme.primary)
                    }
                    OutlinedTextField(
                        value = state.draft,
                        onValueChange = vm::setDraft,
                        placeholder = { Text("Reply, or type a hint and tap ✨") },
                        modifier = Modifier.weight(1f),
                        maxLines = 5,
                        shape = RoundedCornerShape(24.dp),
                    )
                    IconButton(onClick = vm::send, enabled = state.draft.isNotBlank() && !state.sending) {
                        if (state.sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.AutoMirrored.Filled.Send, "Send")
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (convo != null && (convo.needsHuman || convo.botPaused)) {
                StatusBanner(convo, onHandBack = { vm.setBotPaused(false) })
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.messages, key = { it.id }) { MessageBubble(it) }
            }
        }
    }

    state.summary?.let { summary ->
        ModalBottomSheet(onDismissRequest = vm::dismissSummary) {
            SummaryContent(summary)
        }
    }
}

@Composable
private fun StatusBanner(convo: Conversation, onHandBack: () -> Unit) {
    Surface(color = if (convo.needsHuman) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (convo.needsHuman) "The AI agent handed this chat to you." else "Bot paused — you're handling this chat.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onHandBack) { Text("Hand back to bot") }
        }
    }
}

@Composable
private fun SuggestionRow(suggestions: List<String>, loading: Boolean, onPick: (String) -> Unit) {
    if (loading) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text("  Thinking of replies…", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        suggestions.forEach { text ->
            Card(onClick = { onPick(text) }, modifier = Modifier.widthIn(max = 260.dp)) {
                Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 4, modifier = Modifier.padding(10.dp))
            }
        }
    }
}

@Composable
private fun MessageBubble(m: ChatMessage) {
    val incoming = m.direction == "in"
    val colors = MaterialTheme.colorScheme
    val (bg, label) = when (m.sender) {
        "customer" -> colors.surfaceVariant to null
        "auto_rule" -> colors.tertiaryContainer to "Auto-reply"
        "ai_agent" -> colors.secondaryContainer to "AI agent"
        else -> colors.primaryContainer to null
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (incoming) Alignment.CenterStart else Alignment.CenterEnd) {
        Surface(
            color = bg,
            shape = RoundedCornerShape(
                topStart = 16.dp, topEnd = 16.dp,
                bottomStart = if (incoming) 4.dp else 16.dp, bottomEnd = if (incoming) 16.dp else 4.dp,
            ),
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                label?.let { Text(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                SelectionContainer { Text(m.text) }
                Text(
                    clockTime(m.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}

@Composable
private fun SummaryContent(s: ChatSummary) {
    val sentimentColor = when (s.sentiment) {
        "positive" -> Color(0xFF2E7D32)
        "negative" -> Color(0xFFC62828)
        "mixed" -> Color(0xFFEF6C00)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Chat summary", style = MaterialTheme.typography.titleLarge)
        Text(s.summary)
        Text("Customer wants: ${s.customerIntent}", fontWeight = FontWeight.SemiBold)
        Text("Sentiment: ${s.sentiment}", color = sentimentColor, style = MaterialTheme.typography.labelLarge)
        if (s.keyPoints.isNotEmpty()) {
            Text("Key details", style = MaterialTheme.typography.titleSmall)
            s.keyPoints.forEach { Text("• $it") }
        }
        if (s.actionItems.isNotEmpty()) {
            Text("To do", style = MaterialTheme.typography.titleSmall)
            s.actionItems.forEach { Text("☐ $it") }
        }
    }
}
