package com.pandr.chatpilot.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pandr.chatpilot.data.Conversation
import com.pandr.chatpilot.data.Presence
import com.pandr.chatpilot.data.PresenceRequest
import com.pandr.chatpilot.data.Repository
import com.pandr.chatpilot.ui.relativeTime
import com.pandr.chatpilot.ui.rememberRepository
import com.pandr.chatpilot.ui.theme.platformColor
import com.pandr.chatpilot.ui.theme.platformLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class InboxFilter(val label: String) { All("All"), NeedsYou("Needs you"), Unread("Unread") }

data class InboxState(
    val conversations: List<Conversation> = emptyList(),
    val presence: Presence? = null,
    val filter: InboxFilter = InboxFilter.All,
    val refreshing: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

class InboxViewModel(private val repo: Repository) : ViewModel() {
    val state = MutableStateFlow(InboxState())

    fun refresh(showSpinner: Boolean = false) = viewModelScope.launch {
        if (showSpinner) state.update { it.copy(refreshing = true) }
        try {
            val api = repo.api()
            val conversations = api.conversations()
            val presence = api.presence()
            state.update { it.copy(conversations = conversations, presence = presence, loaded = true, error = null) }
        } catch (t: Throwable) {
            state.update { it.copy(error = repo.describe(t), loaded = true) }
        } finally {
            state.update { it.copy(refreshing = false) }
        }
    }

    fun setFilter(filter: InboxFilter) = state.update { it.copy(filter = filter) }

    fun setPresence(status: String) = viewModelScope.launch {
        try {
            val p = repo.api().setPresence(PresenceRequest(status))
            state.update { it.copy(presence = p) }
        } catch (t: Throwable) {
            state.update { it.copy(error = repo.describe(t)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(onOpen: (String) -> Unit) {
    val repo = rememberRepository()
    val vm: InboxViewModel = viewModel { InboxViewModel(repo) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // Live-ish updates while the inbox is on screen.
    LaunchedEffect(Unit) {
        while (true) {
            vm.refresh()
            delay(5_000)
        }
    }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it) } }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Inbox") },
                actions = { PresenceButton(state.presence) { vm.setPresence(it) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InboxFilter.entries.forEach { f ->
                    val count = when (f) {
                        InboxFilter.All -> 0
                        InboxFilter.NeedsYou -> state.conversations.count { it.needsHuman }
                        InboxFilter.Unread -> state.conversations.count { it.unread > 0 }
                    }
                    FilterChip(
                        selected = state.filter == f,
                        onClick = { vm.setFilter(f) },
                        label = { Text(if (count > 0) "${f.label} ($count)" else f.label) },
                    )
                }
            }
            val visible = state.conversations.filter {
                when (state.filter) {
                    InboxFilter.All -> true
                    InboxFilter.NeedsYou -> it.needsHuman
                    InboxFilter.Unread -> it.unread > 0
                }
            }
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = { vm.refresh(showSpinner = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state.loaded && visible.isEmpty()) {
                    Text(
                        if (state.conversations.isEmpty()) "No conversations yet.\nMessages to your connected Pages appear here."
                        else "Nothing here.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(visible, key = { it.id }) { convo ->
                        ConversationRow(convo, onClick = { onOpen(convo.id) })
                        HorizontalDivider(Modifier.padding(start = 76.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PresenceButton(presence: Presence?, onSet: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val available = presence?.available == true
    val modeLabel = when (presence?.status) {
        "online" -> "Online"
        "away" -> "Away"
        else -> "Auto"
    }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(
                Icons.Filled.Circle, contentDescription = null, modifier = Modifier.size(10.dp),
                tint = if (available) Color(0xFF2E7D32) else Color(0xFF9E9E9E),
            )
            Spacer(Modifier.width(6.dp))
            Text(if (available) "Available · $modeLabel" else "Away · $modeLabel")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                "auto" to "Auto (online while app is open)",
                "online" to "Online — I'm handling chats",
                "away" to "Away — let the AI agent reply",
            ).forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSet(value) })
            }
        }
    }
}

@Composable
private fun ConversationRow(convo: Conversation, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).background(platformColor(convo.platform), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(convo.displayName.first().uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    convo.displayName,
                    fontWeight = if (convo.unread > 0) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text(relativeTime(convo.lastMessageAt), style = MaterialTheme.typography.labelSmall)
            }
            Text(
                convo.lastMessageText.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(platformLabel(convo.platform), style = MaterialTheme.typography.labelSmall, color = platformColor(convo.platform))
                if (convo.needsHuman) StatusTag("Needs you", MaterialTheme.colorScheme.error)
                else if (convo.botPaused) StatusTag("Bot paused", MaterialTheme.colorScheme.outline)
            }
        }
        if (convo.unread > 0) {
            Spacer(Modifier.width(8.dp))
            Badge { Text(convo.unread.toString()) }
        }
    }
}

@Composable
private fun StatusTag(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.SemiBold,
    )
}
