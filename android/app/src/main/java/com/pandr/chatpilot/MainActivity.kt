package com.pandr.chatpilot

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pandr.chatpilot.ui.chat.ChatScreen
import com.pandr.chatpilot.ui.inbox.InboxScreen
import com.pandr.chatpilot.ui.rules.RulesScreen
import com.pandr.chatpilot.ui.settings.SettingsScreen
import com.pandr.chatpilot.ui.theme.ChatPilotTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("inbox", "Inbox", Icons.AutoMirrored.Filled.Chat),
    Tab("rules", "Auto-replies", Icons.Filled.Bolt),
    Tab("settings", "Settings", Icons.Filled.Settings),
)

class MainActivity : ComponentActivity() {

    /** Set when the app is opened from a notification. */
    private val openConversation = mutableStateOf<String?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openConversation.value = intent.getStringExtra(EXTRA_CONVERSATION_ID)
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

        val repo = (application as ChatPilotApp).repository

        // While the app is on screen, tell the server a moderator is around (used by "Auto" presence).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    runCatching { repo.api().heartbeat() }
                    delay(60_000)
                }
            }
        }

        setContent {
            ChatPilotTheme {
                val nav = rememberNavController()
                val backStack by nav.currentBackStackEntryAsState()
                val route = backStack?.destination?.route

                val target by openConversation
                LaunchedEffect(target) {
                    target?.let {
                        nav.navigate("chat/${Uri.encode(it)}")
                        openConversation.value = null
                    }
                }

                Scaffold(
                    // Each screen handles its own status-bar / keyboard insets.
                    contentWindowInsets = WindowInsets(0),
                    bottomBar = {
                        if (tabs.any { it.route == route }) {
                            NavigationBar {
                                tabs.forEach { tab ->
                                    NavigationBarItem(
                                        selected = route == tab.route,
                                        onClick = {
                                            nav.navigate(tab.route) {
                                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        icon = { Icon(tab.icon, contentDescription = null) },
                                        label = { Text(tab.label) },
                                    )
                                }
                            }
                        }
                    },
                ) { padding ->
                    NavHost(nav, startDestination = "inbox", modifier = Modifier.padding(bottom = padding.calculateBottomPadding())) {
                        composable("inbox") {
                            InboxScreen(onOpen = { id -> nav.navigate("chat/${Uri.encode(id)}") })
                        }
                        composable("rules") { RulesScreen() }
                        composable("settings") { SettingsScreen() }
                        composable(
                            "chat/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType }),
                        ) { entry ->
                            ChatScreen(
                                conversationId = Uri.decode(entry.arguments?.getString("id").orEmpty()),
                                onBack = { nav.popBackStack() },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_CONVERSATION_ID)?.let { openConversation.value = it }
    }

    companion object {
        const val EXTRA_CONVERSATION_ID = "conversation_id"
    }
}
