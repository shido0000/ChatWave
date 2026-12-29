package com.example.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ChatEntity
import com.example.data.local.UserEntity
import com.example.ui.components.AvatarCircle
import com.example.ui.components.EmptyStateView
import com.example.ui.components.SyncStatusBanner
import com.example.ui.state.UiState
import com.example.ui.theme.ChatWaveTheme
import com.example.ui.theme.Spacing
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsListScreen(
    chatsState: UiState<List<ChatEntity>>,
    users: List<UserEntity>,
    currentUserId: String,
    typingPeers: Map<String, List<String>>,
    isOnline: Boolean,
    firebaseAvailable: Boolean,
    pendingCount: Int,
    onOpenChat: (String) -> Unit,
    onNewChatClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    val userMap = remember(users) { users.associateBy { it.uid } }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.chats_title), fontWeight = FontWeight.Bold)
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = stringResource(R.string.auth_e2ee_badge),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNewChatClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("new_chat_fab"),
            ) {
                Icon(Icons.Default.AddComment, contentDescription = stringResource(R.string.chats_new_chat))
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            SyncStatusBanner(isOnline = isOnline, firebaseAvailable = firebaseAvailable, pendingCount = pendingCount)

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.chats_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.action_search)) },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                    .testTag("chats_search_input"),
            )

            when (chatsState) {
                UiState.Loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                is UiState.Error -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(chatsState.message, color = MaterialTheme.colorScheme.error)
                    }
                }
                is UiState.Success -> {
                    val filtered = remember(chatsState.data, searchQuery) {
                        if (searchQuery.isBlank()) chatsState.data
                        else chatsState.data.filter {
                            it.title.contains(searchQuery, ignoreCase = true) ||
                                it.lastMessagePreview.contains(searchQuery, ignoreCase = true)
                        }
                    }
                    if (filtered.isEmpty()) {
                        EmptyStateView(
                            drawableRes = R.drawable.img_empty_chats,
                            title = stringResource(R.string.chats_empty_title),
                            subtitle = stringResource(R.string.chats_empty_subtitle),
                            ctaLabel = stringResource(R.string.chats_empty_cta),
                            onCtaClick = onNewChatClick,
                        )
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(filtered, key = { it.id }) { chat ->
                                val isTyping = typingPeers[chat.id]?.isNotEmpty() == true
                                val peerUid = if (chat.type == "direct") {
                                    chat.membersJson.removeSurrounding("[", "]")
                                        .split(",")
                                        .map { it.trim().trim('"') }
                                        .firstOrNull { it.isNotBlank() && it != currentUserId }
                                } else null
                                val peer = peerUid?.let { userMap[it] }
                                ChatListRow(
                                    chat = chat,
                                    peerOnline = peer?.isOnline == true,
                                    isTyping = isTyping,
                                    onClick = { onOpenChat(chat.id) },
                                )
                                HorizontalDivider(modifier = Modifier.padding(start = 76.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatListRow(
    chat: ChatEntity,
    peerOnline: Boolean,
    isTyping: Boolean,
    onClick: () -> Unit,
) {
    val timeText = remember(chat.lastMessageAt) {
        if (chat.lastMessageAt > 0L) DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(chat.lastMessageAt)) else ""
    }
    val unreadCd = stringResource(R.string.chats_unread_cd, chat.unreadCount)

    ListItem(
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag("chat_item_${chat.id}"),
        leadingContent = {
            if (chat.type == "group") {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Group, contentDescription = chat.title, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            } else {
                AvatarCircle(name = chat.title, photoUrl = chat.photoUrl, isOnline = peerOnline)
            }
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = chat.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (chat.securityCodeChanged) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = stringResource(R.string.chat_security_code_changed),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
        supportingContent = {
            Text(
                text = when {
                    isTyping -> stringResource(R.string.chats_typing_indicator)
                    chat.lastMessagePreview.isNotBlank() -> chat.lastMessagePreview
                    else -> stringResource(R.string.chats_encrypted_preview)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (isTyping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (timeText.isNotBlank()) {
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (chat.unreadCount > 0) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.semantics { contentDescription = unreadCd },
                    ) {
                        Text(
                            text = chat.unreadCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    users: List<UserEntity>,
    currentUserId: String,
    onStartDirectChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val contacts = remember(users, currentUserId, query) {
        users.filter { it.uid != currentUserId }
            .filter { query.isBlank() || it.displayName.contains(query, ignoreCase = true) || it.about.contains(query, ignoreCase = true) }
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(stringResource(R.string.contacts_title)) }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.contacts_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.action_search)) },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                    .testTag("contacts_search_input"),
            )
            if (contacts.isEmpty()) {
                EmptyStateView(
                    drawableRes = R.drawable.img_empty_chats,
                    title = stringResource(R.string.contacts_empty_title),
                    subtitle = stringResource(R.string.contacts_empty_subtitle),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(contacts, key = { it.uid }) { user ->
                        ListItem(
                            modifier = Modifier
                                .clickable { onStartDirectChat(user.uid) }
                                .testTag("contact_item_${user.uid}"),
                            leadingContent = { AvatarCircle(user.displayName, user.photoUrl, user.isOnline) },
                            headlineContent = { Text(user.displayName, style = MaterialTheme.typography.titleMedium) },
                            supportingContent = { Text(user.about, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatGroupScreen(
    users: List<UserEntity>,
    currentUserId: String,
    isPremiumOrAdmin: Boolean,
    activeGroupCount: Int,
    onBack: () -> Unit,
    onStartDirectChat: (String) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit,
) {
    var isGroupMode by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    val selectedUids = remember { mutableStateListOf<String>() }
    val contacts = remember(users, currentUserId) { users.filter { it.uid != currentUserId } }
    val groupLimitBlocked = isGroupMode && !isPremiumOrAdmin && activeGroupCount >= 3

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.new_chat_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("new_chat_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = Spacing.md),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.new_group_toggle), style = MaterialTheme.typography.titleMedium)
                Switch(
                    checked = isGroupMode,
                    onCheckedChange = { isGroupMode = it },
                    modifier = Modifier.testTag("new_group_switch"),
                )
            }

            if (isGroupMode) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text(stringResource(R.string.new_group_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_group_name_input"),
                )
                Spacer(Modifier.height(Spacing.xs))
                if (groupLimitBlocked) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.new_group_limit_reached),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(Spacing.sm),
                        )
                    }
                    Spacer(Modifier.height(Spacing.xs))
                }
            }

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(contacts, key = { it.uid }) { user ->
                    val checked = user.uid in selectedUids
                    ListItem(
                        modifier = Modifier.clickable {
                            if (!isGroupMode) {
                                onStartDirectChat(user.uid)
                            } else {
                                if (checked) selectedUids.remove(user.uid) else selectedUids.add(user.uid)
                            }
                        },
                        leadingContent = { AvatarCircle(user.displayName, user.photoUrl, user.isOnline) },
                        headlineContent = { Text(user.displayName) },
                        supportingContent = { Text(user.about, maxLines = 1) },
                        trailingContent = if (isGroupMode) {
                            {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (checked) selectedUids.remove(user.uid) else selectedUids.add(user.uid)
                                    },
                                )
                            }
                        } else null,
                    )
                }
            }

            if (isGroupMode) {
                Button(
                    onClick = { onCreateGroup(groupName, selectedUids.toList()) },
                    enabled = !groupLimitBlocked && groupName.isNotBlank() && selectedUids.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Spacing.md)
                        .height(50.dp)
                        .testTag("create_group_button"),
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(Spacing.xs))
                    Text(stringResource(R.string.new_group_create_cta))
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Chats Light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Chats Dark")
@Composable
private fun ChatsPreview() {
    ChatWaveTheme {
        ChatsListScreen(
            chatsState = UiState.Success(
                listOf(
                    ChatEntity(
                        compositeId = "u1:c1",
                        id = "c1",
                        ownerUid = "u1",
                        type = "direct",
                        title = "Mateo Rivera",
                        createdBy = "u1",
                        createdAt = System.currentTimeMillis(),
                        lastMessagePreview = "Keys verified on both devices",
                        lastMessageAt = System.currentTimeMillis(),
                        unreadCount = 2,
                    ),
                ),
            ),
            users = emptyList(),
            currentUserId = "u1",
            typingPeers = emptyMap(),
            isOnline = true,
            firebaseAvailable = true,
            pendingCount = 0,
            onOpenChat = {},
            onNewChatClick = {},
        )
    }
}
