package com.pandr.chatpilot.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pandr.chatpilot.data.BotSettings
import com.pandr.chatpilot.data.ConnectedPage
import com.pandr.chatpilot.data.PageInput
import com.pandr.chatpilot.data.Presence
import com.pandr.chatpilot.data.Repository
import com.pandr.chatpilot.ui.rememberRepository
import com.pandr.chatpilot.ui.theme.platformLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsState(
    val serverUrl: String = "",
    val apiToken: String = "",
    val settings: BotSettings? = null,
    val presence: Presence? = null,
    val pages: List<ConnectedPage> = emptyList(),
    val dirty: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null,
)

class SettingsViewModel(private val repo: Repository) : ViewModel() {
    val state = MutableStateFlow(SettingsState())

    init {
        viewModelScope.launch {
            val conn = repo.connection.first()
            state.update { it.copy(serverUrl = conn.serverUrl, apiToken = conn.apiToken) }
            if (conn.isConfigured) load()
        }
    }

    private fun say(message: String) = state.update { it.copy(message = message) }

    private suspend fun load() {
        try {
            val api = repo.api()
            val settings = api.settings()
            val presence = api.presence()
            val pages = api.pages()
            state.update { it.copy(settings = settings, presence = presence, pages = pages, dirty = false) }
        } catch (t: Throwable) {
            say(repo.describe(t))
        }
    }

    fun setServerUrl(v: String) = state.update { it.copy(serverUrl = v) }
    fun setApiToken(v: String) = state.update { it.copy(apiToken = v) }

    fun connect() = viewModelScope.launch {
        repo.saveConnection(state.value.serverUrl, state.value.apiToken)
        load()
        if (state.value.settings != null) say("Connected ✓")
    }

    fun edit(transform: (BotSettings) -> BotSettings) =
        state.update { s -> s.settings?.let { s.copy(settings = transform(it), dirty = true) } ?: s }

    fun save() = viewModelScope.launch {
        val settings = state.value.settings ?: return@launch
        state.update { it.copy(saving = true) }
        try {
            val api = repo.api()
            val saved = api.saveSettings(settings)
            val presence = api.presence()
            state.update { it.copy(settings = saved, presence = presence, dirty = false) }
            say("Settings saved")
        } catch (t: Throwable) {
            say(repo.describe(t))
        } finally {
            state.update { it.copy(saving = false) }
        }
    }

    fun addPage(page: PageInput) = viewModelScope.launch {
        try {
            val api = repo.api()
            api.addPage(page)
            val pages = api.pages()
            state.update { it.copy(pages = pages) }
            say("${page.name} connected")
        } catch (t: Throwable) {
            say(repo.describe(t))
        }
    }

    fun removePage(id: String) = viewModelScope.launch {
        try {
            val api = repo.api()
            api.deletePage(id)
            val pages = api.pages()
            state.update { it.copy(pages = pages) }
        } catch (t: Throwable) {
            say(repo.describe(t))
        }
    }

    fun messageShown() = state.update { it.copy(message = null) }
}

private val dayLabels = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen() {
    val repo = rememberRepository()
    val vm: SettingsViewModel = viewModel { SettingsViewModel(repo) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var addingPage by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                actions = {
                    if (state.dirty) {
                        TextButton(onClick = { vm.save() }, enabled = !state.saving) { Text("Save") }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Server")
            OutlinedTextField(
                state.serverUrl, vm::setServerUrl, label = { Text("Server URL") },
                placeholder = { Text("https://bot.example.com") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                state.apiToken, vm::setApiToken, label = { Text("API token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { vm.connect() }) { Text("Save & connect") }

            val s = state.settings
            if (s != null) {

                Section("Moderator status")
                Text(
                    if (state.presence?.available == true) "You're available — the AI agent stays quiet (in \"When I'm away\" mode)."
                    else "You're away — the AI agent will answer customers (if enabled).",
                    style = MaterialTheme.typography.bodySmall,
                )
                ChoiceChips(
                    listOf("auto" to "Auto", "online" to "Online", "away" to "Away"),
                    s.moderatorStatus,
                ) { v -> vm.edit { it.copy(moderatorStatus = v) } }
                NumberField("In Auto, consider me away after (minutes with app closed)", s.heartbeatTimeoutMinutes) { n ->
                    vm.edit { it.copy(heartbeatTimeoutMinutes = n.coerceAtLeast(1)) }
                }

                Section("AI agent")
                ChoiceChips(
                    listOf("off" to "Off", "when_away" to "When I'm away", "always" to "Always"),
                    s.agentMode,
                ) { v -> vm.edit { it.copy(agentMode = v) } }
                NumberField("Wait before AI replies (seconds)", s.agentReplyDelaySeconds) { n ->
                    vm.edit { it.copy(agentReplyDelaySeconds = n) }
                }
                NumberField("Stay quiet in chats a person answered in the last (minutes)", s.humanGraceMinutes) { n ->
                    vm.edit { it.copy(humanGraceMinutes = n) }
                }
                ToggleRow("Keyword auto-replies", s.autoRulesEnabled) { v -> vm.edit { it.copy(autoRulesEnabled = v) } }

                Section("Business hours")
                ToggleRow("Only count me available during business hours", s.businessHours.enabled) { v ->
                    vm.edit { it.copy(businessHours = it.businessHours.copy(enabled = v)) }
                }
                if (s.businessHours.enabled) {
                    OutlinedTextField(
                        s.businessHours.timezone, { v -> vm.edit { it.copy(businessHours = it.businessHours.copy(timezone = v)) } },
                        label = { Text("Time zone (e.g. Asia/Manila)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            s.businessHours.start, { v -> vm.edit { it.copy(businessHours = it.businessHours.copy(start = v)) } },
                            label = { Text("Opens (HH:MM)") }, singleLine = true, modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            s.businessHours.end, { v -> vm.edit { it.copy(businessHours = it.businessHours.copy(end = v)) } },
                            label = { Text("Closes (HH:MM)") }, singleLine = true, modifier = Modifier.weight(1f),
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        dayLabels.forEachIndexed { day, label ->
                            val on = day in s.businessHours.days
                            FilterChip(
                                selected = on,
                                onClick = {
                                    vm.edit {
                                        val days = if (on) it.businessHours.days - day else (it.businessHours.days + day).sorted()
                                        it.copy(businessHours = it.businessHours.copy(days = days))
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                Section("What the AI knows")
                OutlinedTextField(
                    s.businessName, { v -> vm.edit { it.copy(businessName = v) } },
                    label = { Text("Business name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    s.businessInfo, { v -> vm.edit { it.copy(businessInfo = v) } },
                    label = { Text("Business info / FAQ") },
                    placeholder = { Text("Products, prices, hours, location, delivery, payment methods, policies…") },
                    minLines = 6, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    s.agentInstructions, { v -> vm.edit { it.copy(agentInstructions = v) } },
                    label = { Text("Tone & instructions") }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    s.aiDisclosure, { v -> vm.edit { it.copy(aiDisclosure = v) } },
                    label = { Text("AI disclosure (sent before the first AI reply)") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    s.handoffMessage, { v -> vm.edit { it.copy(handoffMessage = v) } },
                    label = { Text("Hand-off message") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { vm.save() }, enabled = state.dirty && !state.saving, modifier = Modifier.fillMaxWidth()) {
                    Text("Save settings")
                }

                Section("Connected Pages & Instagram accounts")
                if (state.pages.isEmpty()) {
                    Text("None yet. Add your Facebook Page and/or Instagram account so the bot can reply.", style = MaterialTheme.typography.bodySmall)
                }
                state.pages.forEach { page ->
                    ListItem(
                        headlineContent = { Text(page.name) },
                        supportingContent = { Text("${platformLabel(page.platform)} · ${page.id}") },
                        trailingContent = {
                            IconButton(onClick = { vm.removePage(page.id) }) { Icon(Icons.Filled.Delete, "Remove") }
                        },
                    )
                }
                OutlinedButton(onClick = { addingPage = true }) { Text("Add Page / Instagram account") }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (addingPage) {
        AddPageDialog(onDismiss = { addingPage = false }, onAdd = { vm.addPage(it); addingPage = false })
    }
}

@Composable
private fun Section(title: String) {
    Column {
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ChoiceChips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NumberField(label: String, value: Int, onChange: (Int) -> Unit) {
    OutlinedTextField(
        value = value.toString(),
        onValueChange = { text -> onChange(text.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AddPageDialog(onDismiss: () -> Unit, onAdd: (PageInput) -> Unit) {
    var platform by remember { mutableStateOf("messenger") }
    var id by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect an account") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceChips(listOf("messenger" to "Facebook Page", "instagram" to "Instagram"), platform) { platform = it }
                OutlinedTextField(
                    id, { id = it.filter(Char::isDigit) },
                    label = { Text(if (platform == "instagram") "Instagram account ID" else "Page ID") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(name, { name = it }, label = { Text("Display name") }, singleLine = true)
                OutlinedTextField(
                    token, { token = it }, label = { Text("Page access token") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Text(
                    "For Instagram, use the access token of the Facebook Page linked to that Instagram account.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = id.isNotBlank() && name.isNotBlank() && token.length >= 10,
                onClick = { onAdd(PageInput(id.trim(), platform, name.trim(), token.trim())) },
            ) { Text("Connect") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
