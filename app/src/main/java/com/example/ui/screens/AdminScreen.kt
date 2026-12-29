package com.example.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ChatEntity
import com.example.data.local.ReportEntity
import com.example.data.local.UserEntity
import com.example.ui.components.AvatarCircle
import com.example.ui.theme.ChatWaveTheme
import com.example.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(
    currentUserId: String,
    pinUnlocked: Boolean,
    users: List<UserEntity>,
    chats: List<ChatEntity>,
    reports: List<ReportEntity>,
    logs: List<String>,
    onVerifyPin: suspend (String) -> Boolean,
    onChangePin: (String) -> Unit,
    onSimulateIncoming: (chatId: String, senderName: String, text: String) -> Unit,
    onCreateUser: (name: String, about: String, role: String) -> Unit,
    onDeleteUser: (String) -> Unit,
    onSoftDeleteChat: (String) -> Unit,
    onResolveReport: (ReportEntity) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreateUserDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (pinUnlocked) R.string.admin_title else R.string.admin_pin_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("admin_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        if (!pinUnlocked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(Spacing.lg),
                contentAlignment = Alignment.Center,
            ) {
                Card(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(Spacing.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.admin_pin_title), style = MaterialTheme.typography.headlineSmall)
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = {
                                pinInput = it
                                pinError = false
                            },
                            label = { Text(stringResource(R.string.admin_pin_hint)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            isError = pinError,
                            modifier = Modifier.fillMaxWidth().testTag("admin_pin_input"),
                        )
                        if (pinError) {
                            Text(
                                text = stringResource(R.string.admin_pin_invalid),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    val ok = onVerifyPin(pinInput)
                                    pinError = !ok
                                }
                            },
                            enabled = pinInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_pin_unlock_button"),
                        ) {
                            Text(stringResource(R.string.admin_pin_unlock))
                        }
                    }
                }
            }
        } else {
            val tabTitles = listOf(
                stringResource(R.string.admin_tab_overview),
                stringResource(R.string.admin_tab_users),
                stringResource(R.string.admin_tab_chats),
                stringResource(R.string.admin_tab_reports),
                stringResource(R.string.admin_tab_logs),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.admin_e2ee_notice), style = MaterialTheme.typography.bodySmall)
                    }
                }

                SecondaryScrollableTabRow(selectedTabIndex = selectedTab) {
                    tabTitles.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = { Text(title) },
                            modifier = Modifier.testTag("admin_tab_$idx"),
                        )
                    }
                }

                when (selectedTab) {
                    0 -> AdminOverviewTab(
                        userCount = users.size,
                        chatCount = chats.size,
                        openReportCount = reports.count { it.status == "open" },
                        chats = chats,
                        onChangePin = onChangePin,
                        onSimulateIncoming = onSimulateIncoming,
                    )
                    1 -> AdminUsersTab(
                        currentUserId = currentUserId,
                        users = users,
                        onOpenCreateUser = { showCreateUserDialog = true },
                        onDeleteUser = onDeleteUser,
                    )
                    2 -> AdminChatsTab(
                        chats = chats,
                        onSoftDeleteChat = onSoftDeleteChat,
                    )
                    3 -> AdminReportsTab(
                        reports = reports,
                        onResolveReport = onResolveReport,
                    )
                    4 -> AdminLogsTab(logs = logs)
                }
            }
        }
    }

    if (showCreateUserDialog) {
        var name by remember { mutableStateOf("") }
        var about by remember { mutableStateOf("") }
        var role by remember { mutableStateOf("user") }
        AlertDialog(
            onDismissRequest = { showCreateUserDialog = false },
            title = { Text(stringResource(R.string.admin_create_user)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.auth_display_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_create_user_name"),
                    )
                    OutlinedTextField(
                        value = about,
                        onValueChange = { about = it },
                        label = { Text(stringResource(R.string.auth_about_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_create_user_about"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        FilterChip(selected = role == "user", onClick = { role = "user" }, label = { Text(stringResource(R.string.admin_role_user)) })
                        FilterChip(selected = role == "admin", onClick = { role = "admin" }, label = { Text(stringResource(R.string.admin_role_admin)) })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateUser(name, about, role)
                        showCreateUserDialog = false
                    },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.testTag("admin_create_user_confirm"),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateUserDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AdminOverviewTab(
    userCount: Int,
    chatCount: Int,
    openReportCount: Int,
    chats: List<ChatEntity>,
    onChangePin: (String) -> Unit,
    onSimulateIncoming: (chatId: String, senderName: String, text: String) -> Unit,
) {
    var newPin by remember { mutableStateOf("") }
    var simChatId by remember(chats) { mutableStateOf(chats.firstOrNull()?.id ?: "") }
    val defaultSimText = stringResource(R.string.admin_sim_default_text)
    var simText by remember(defaultSimText) { mutableStateOf(defaultSimText) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            MetricCard(label = stringResource(R.string.admin_tab_users), value = userCount.toString(), modifier = Modifier.weight(1f))
            MetricCard(label = stringResource(R.string.admin_tab_chats), value = chatCount.toString(), modifier = Modifier.weight(1f))
            MetricCard(label = stringResource(R.string.admin_tab_reports), value = openReportCount.toString(), modifier = Modifier.weight(1f))
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(stringResource(R.string.admin_change_pin), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it },
                    label = { Text(stringResource(R.string.admin_new_pin_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_new_pin_input"),
                )
                Button(
                    onClick = {
                        onChangePin(newPin)
                        newPin = ""
                    },
                    enabled = newPin.trim().length >= 4,
                    modifier = Modifier.align(Alignment.End).testTag("admin_change_pin_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(stringResource(R.string.admin_simulate_incoming), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (chats.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        chats.take(3).forEach { chat ->
                            FilterChip(
                                selected = simChatId == chat.id,
                                onClick = { simChatId = chat.id },
                                label = { Text(chat.title.take(18)) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = simText,
                    onValueChange = { simText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_sim_text_input"),
                )
                OutlinedButton(
                    onClick = {
                        val target = chats.firstOrNull { it.id == simChatId } ?: chats.firstOrNull()
                        if (target != null) {
                            onSimulateIncoming(target.id, target.title, simText)
                        }
                    },
                    enabled = chats.isNotEmpty() && simText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("admin_simulate_button"),
                ) {
                    Text(stringResource(R.string.admin_simulate_incoming))
                }
            }
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(Spacing.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AdminUsersTab(
    currentUserId: String,
    users: List<UserEntity>,
    onOpenCreateUser: () -> Unit,
    onDeleteUser: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = onOpenCreateUser,
            modifier = Modifier.fillMaxWidth().padding(Spacing.md).testTag("admin_add_user_button"),
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.admin_create_user))
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(users, key = { it.uid }) { user ->
                ListItem(
                    leadingContent = { AvatarCircle(user.displayName, user.photoUrl, user.isOnline, size = 40.dp) },
                    headlineContent = { Text("${user.displayName} (${user.role})") },
                    supportingContent = { Text(user.uid, style = MaterialTheme.typography.labelSmall) },
                    trailingContent = if (user.uid != currentUserId) {
                        {
                            IconButton(onClick = { onDeleteUser(user.uid) }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    } else null,
                )
            }
        }
    }
}

@Composable
private fun AdminChatsTab(
    chats: List<ChatEntity>,
    onSoftDeleteChat: (String) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(chats, key = { it.id }) { chat ->
            val memberCount = chat.membersJson.removeSurrounding("[", "]").split(",").count { it.isNotBlank() }
            val updated = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(chat.updatedAt.coerceAtLeast(chat.createdAt)))
            ListItem(
                headlineContent = { Text("${chat.title} (${chat.type})") },
                supportingContent = { Text("ID: ${chat.id} • $memberCount • $updated") },
                trailingContent = {
                    IconButton(onClick = { onSoftDeleteChat(chat.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.admin_moderate_delete), tint = MaterialTheme.colorScheme.error)
                    }
                },
            )
        }
    }
}

@Composable
private fun AdminReportsTab(
    reports: List<ReportEntity>,
    onResolveReport: (ReportEntity) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(reports, key = { it.id }) { report ->
            ListItem(
                headlineContent = { Text("${report.reason} (${report.status})") },
                supportingContent = { Text("Chat: ${report.chatId} • Target: ${report.targetUid}") },
                trailingContent = if (report.status != "resolved") {
                    {
                        TextButton(onClick = { onResolveReport(report) }) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.admin_resolve_report))
                        }
                    }
                } else null,
            )
        }
    }
}

@Composable
private fun AdminLogsTab(logs: List<String>) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        items(logs) { log ->
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                Text(log, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(Spacing.sm))
            }
        }
    }
}

@Preview(showBackground = true, name = "Admin Pin Light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Admin Pin Dark")
@Composable
private fun AdminPreview() {
    ChatWaveTheme {
        AdminScreen(
            currentUserId = "u1",
            pinUnlocked = true,
            users = listOf(UserEntity(uid = "u1", displayName = "Admin User", role = "admin")),
            chats = emptyList(),
            reports = emptyList(),
            logs = listOf("12:00 PM • Admin console unlocked"),
            onVerifyPin = { true },
            onChangePin = {},
            onSimulateIncoming = { _, _, _ -> },
            onCreateUser = { _, _, _ -> },
            onDeleteUser = {},
            onSoftDeleteChat = {},
            onResolveReport = {},
            onBack = {},
        )
    }
}
