package com.pandr.chatpilot.ui.rules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pandr.chatpilot.data.Repository
import com.pandr.chatpilot.data.Rule
import com.pandr.chatpilot.ui.rememberRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val matchTypes = listOf(
    "contains" to "Contains keyword",
    "exact" to "Exact message",
    "starts_with" to "Starts with",
    "regex" to "Regex",
    "first_message" to "First message (welcome)",
)

private val platforms = listOf("all" to "All", "messenger" to "Messenger", "instagram" to "Instagram")

private fun describe(rule: Rule): String = when (rule.matchType) {
    "first_message" -> "When a new customer writes for the first time"
    "contains" -> "When the message contains: ${rule.pattern}"
    "exact" -> "When the message is exactly: ${rule.pattern}"
    "starts_with" -> "When the message starts with: ${rule.pattern}"
    else -> "When the message matches /${rule.pattern}/"
}

data class RulesState(val rules: List<Rule> = emptyList(), val error: String? = null)

class RulesViewModel(private val repo: Repository) : ViewModel() {
    val state = MutableStateFlow(RulesState())

    init {
        load()
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            state.update { it.copy(error = repo.describe(t)) }
        }
    }

    fun load() = viewModelScope.launch {
        guarded {
            val rules = repo.api().rules()
            state.update { it.copy(rules = rules, error = null) }
        }
    }

    fun save(rule: Rule) = viewModelScope.launch {
        guarded {
            val api = repo.api()
            if (rule.id == null) api.createRule(rule) else api.updateRule(rule.id, rule)
            val rules = api.rules()
            state.update { it.copy(rules = rules) }
        }
    }

    fun delete(rule: Rule) = viewModelScope.launch {
        guarded {
            val api = repo.api()
            rule.id?.let { api.deleteRule(it) }
            val rules = api.rules()
            state.update { it.copy(rules = rules) }
        }
    }

    fun clearError() = state.update { it.copy(error = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen() {
    val repo = rememberRepository()
    val vm: RulesViewModel = viewModel { RulesViewModel(repo) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<Rule?>(null) }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            vm.clearError()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("Auto-replies") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = Rule() },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New rule") },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "Rules answer instantly, before the AI agent. The highest-priority matching rule wins. " +
                        "For keywords, separate alternatives with commas: price, how much, cost",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.rules, key = { it.id ?: 0 }) { rule ->
                Card(onClick = { editing = rule }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.name, fontWeight = FontWeight.SemiBold)
                            Text(describe(rule), style = MaterialTheme.typography.bodySmall)
                            Text(
                                "→ ${rule.response}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(checked = rule.enabled, onCheckedChange = { vm.save(rule.copy(enabled = it)) })
                    }
                }
            }
        }
    }

    editing?.let { rule ->
        RuleEditor(
            initial = rule,
            onDismiss = { editing = null },
            onSave = { vm.save(it); editing = null },
            onDelete = { vm.delete(rule); editing = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditor(initial: Rule, onDismiss: () -> Unit, onSave: (Rule) -> Unit, onDelete: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var matchType by remember { mutableStateOf(initial.matchType) }
    var pattern by remember { mutableStateOf(initial.pattern) }
    var response by remember { mutableStateOf(initial.response) }
    var platform by remember { mutableStateOf(initial.platform) }
    var priority by remember { mutableStateOf(initial.priority.toString()) }
    val needsPattern = matchType != "first_message"
    val valid = name.isNotBlank() && response.isNotBlank() && (!needsPattern || pattern.isNotBlank())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == null) "New auto-reply" else "Edit auto-reply") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Text("Trigger", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    matchTypes.forEach { (value, label) ->
                        FilterChip(selected = matchType == value, onClick = { matchType = value }, label = { Text(label) })
                    }
                }
                if (needsPattern) {
                    OutlinedTextField(
                        pattern, { pattern = it },
                        label = { Text(if (matchType == "contains") "Keywords (comma-separated)" else "Text") },
                    )
                }
                OutlinedTextField(response, { response = it }, label = { Text("Reply with") }, minLines = 3)
                Text("Platform", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    platforms.forEach { (value, label) ->
                        FilterChip(selected = platform == value, onClick = { platform = value }, label = { Text(label) })
                    }
                }
                OutlinedTextField(
                    priority, { priority = it.filter(Char::isDigit) },
                    label = { Text("Priority (higher wins)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (initial.id != null) {
                    TextButton(onClick = onDelete) { Text("Delete rule", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(), matchType = matchType, pattern = pattern.trim(),
                            response = response.trim(), platform = platform, priority = priority.toIntOrNull() ?: 0,
                        )
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
