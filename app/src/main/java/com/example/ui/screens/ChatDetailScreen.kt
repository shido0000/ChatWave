package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.ChatEntity
import com.example.data.local.MessageEntity
import com.example.data.local.ReactionEntity
import com.example.data.local.SafetyNumberEntity
import com.example.data.local.UserEntity
import com.example.ui.components.AvatarCircle
import com.example.ui.components.DateSeparatorChip
import com.example.ui.components.MessageBubble
import com.example.ui.components.SecurityStatusBadge
import com.example.ui.theme.LocalChatWaveColors
import com.example.ui.theme.Spacing
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    chat: ChatEntity?,
    messages: List<MessageEntity>,
    reactions: List<ReactionEntity>,
    users: List<UserEntity>,
    currentUserId: String,
    typingUids: List<String>,
    safetyNumber: SafetyNumberEntity?,
    isRecordingVoice: Boolean,
    recordingSeconds: Int,
    onBack: () -> Unit,
    onLoadOlder: () -> Unit,
    onSendText: (String, MessageEntity?) -> Unit,
    onAttachUri: (android.net.Uri, String) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: (Boolean) -> Unit,
    onTypingChange: (Boolean) -> Unit,
    onEditMessage: (String, String) -> Unit,
    onDeleteForMe: (String) -> Unit,
    onDeleteForEveryone: (String) -> Unit,
    onReactMessage: (String, String) -> Unit,
    onRetryMessage: (String) -> Unit,
    onOpenMedia: (MessageEntity) -> Unit,
    onOpenSafety: (String) -> Unit,
    onOpenGroupInfo: (String) -> Unit,
    onReportMetadata: (String, String?, String) -> Unit,
    onSimulateIncoming: (String) -> Unit,
) {
    val context = LocalContext.current
    val semantic = LocalChatWaveColors.current
    var composerText by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var editTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var selectedMsgForMenu by remember { mutableStateOf<MessageEntity?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showCallDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var reportReason by remember { mutableStateOf("") }
    var micNotice by remember { mutableStateOf(false) }

    val userMap = remember(users) { users.associateBy { it.uid } }
    val peerUid = remember(chat, currentUserId) {
        chat?.membersJson?.removeSurrounding("[", "]")?.split(",")
            ?.map { it.trim().trim('"') }
            ?.firstOrNull { it.isNotBlank() && it != currentUserId }
    }
    val peerUser = peerUid?.let { userMap[it] }

    // Zero-permission Photo Picker for images & videos
    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val mediaType = if (mime.startsWith("video/")) "video" else "image"
            onAttachUri(uri, mediaType)
        }
    }

    // Zero-permission SAF Document Picker
    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onAttachUri(uri, "document")
        }
    }

    // Runtime RECORD_AUDIO permission launcher for voice notes
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onStartRecording()
        } else {
            micNotice = true
        }
    }

    DisposableEffect(chat?.id) {
        onDispose { onTypingChange(false) }
    }

    LaunchedEffect(composerText) {
        onTypingChange(composerText.isNotBlank())
    }

    val subtitle = when {
        typingUids.isNotEmpty() -> stringResource(R.string.chats_typing_indicator)
        chat?.type == "group" -> {
            val count = chat.membersJson.split(",").count { it.isNotBlank() }
            stringResource(R.string.chat_group_members_count, count)
        }
        peerUser?.isOnline == true -> stringResource(R.string.chat_online)
        peerUser != null && peerUser.lastSeenAt > 0L -> stringResource(
            R.string.chat_last_seen,
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(peerUser.lastSeenAt)),
        )
        else -> stringResource(R.string.auth_e2ee_badge)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        modifier = Modifier.clickable {
                            if (chat?.type == "group") onOpenGroupInfo(chat.id)
                            else if (peerUid != null) onOpenSafety(peerUid)
                        },
                    ) {
                        AvatarCircle(
                            name = chat?.title ?: "Chat",
                            photoUrl = chat?.photoUrl,
                            isOnline = peerUser?.isOnline == true,
                            size = 38.dp,
                        )
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = chat?.title ?: "",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (typingUids.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showCallDialog = true }, modifier = Modifier.testTag("chat_call_button")) {
                        Icon(Icons.Default.Call, contentDescription = stringResource(R.string.chat_call_placeholder_title))
                    }
                    Box {
                        IconButton(onClick = { showOverflow = true }, modifier = Modifier.testTag("chat_menu_button")) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                            if (peerUid != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.chat_menu_safety)) },
                                    onClick = {
                                        showOverflow = false
                                        onOpenSafety(peerUid)
                                    },
                                )
                            }
                            if (chat?.type == "group") {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.chat_menu_group_info)) },
                                    onClick = {
                                        showOverflow = false
                                        onOpenGroupInfo(chat.id)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_menu_simulate_incoming)) },
                                onClick = {
                                    showOverflow = false
                                    onSimulateIncoming(peerUser?.displayName ?: "Peer")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_menu_report)) },
                                onClick = {
                                    showOverflow = false
                                    showReportDialog = (peerUid ?: chat?.createdBy ?: "") to null
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                if (replyTarget != null) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.chat_reply_to), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(replyTarget?.plaintextText ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { replyTarget = null }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                            }
                        }
                    }
                }

                if (editTarget != null) {
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.action_edit), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { editTarget = null; composerText = "" }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel))
                            }
                        }
                    }
                }

                if (isRecordingVoice) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { onStopRecording(true) }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_cancel))
                            }
                            Text(
                                text = stringResource(R.string.chat_recording_label, "${recordingSeconds}s"),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { onStopRecording(false) }, modifier = Modifier.testTag("stop_voice_button")) {
                                Icon(Icons.Default.Stop, contentDescription = stringResource(R.string.chat_stop_mic_cd))
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.xs, vertical = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { showAttachSheet = true }, modifier = Modifier.testTag("attach_button")) {
                            Icon(Icons.Default.AttachFile, contentDescription = stringResource(R.string.chat_attach_cd))
                        }
                        OutlinedTextField(
                            value = composerText,
                            onValueChange = { composerText = it },
                            placeholder = { Text(stringResource(R.string.chat_composer_hint)) },
                            maxLines = 4,
                            shape = MaterialTheme.shapes.extraLarge,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("message_composer_input"),
                        )
                        Spacer(Modifier.width(4.dp))
                        if (composerText.isBlank() && editTarget == null) {
                            IconButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    if (granted) onStartRecording() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                modifier = Modifier.testTag("voice_record_button"),
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = stringResource(R.string.chat_mic_cd))
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    val text = composerText.trim()
                                    if (text.isNotEmpty()) {
                                        val editing = editTarget
                                        if (editing != null) {
                                            onEditMessage(editing.id, text)
                                            editTarget = null
                                        } else {
                                            onSendText(text, replyTarget)
                                            replyTarget = null
                                        }
                                        composerText = ""
                                    }
                                },
                                modifier = Modifier.testTag("send_message_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.chat_send_cd), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(semantic.chatBackdropTop, semantic.chatBackdropBottom)))
                .padding(innerPadding),
        ) {
            // Security status bar & key change warning
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { if (peerUid != null) onOpenSafety(peerUid) }
                    .padding(horizontal = Spacing.md, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SecurityStatusBadge(
                    verified = safetyNumber?.verified == true,
                    securityCodeChanged = chat?.securityCodeChanged == true,
                )
                Text(
                    text = stringResource(R.string.chat_e2ee_banner).take(46) + "…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                reverseLayout = true,
            ) {
                itemsIndexed(messages, key = { _, m -> m.id }) { index, msg ->
                    val msgReactions = reactions.filter { it.messageId == msg.id }.map { it.emoji }
                    MessageBubble(
                        message = msg,
                        isMine = msg.senderId == currentUserId,
                        senderName = if (chat?.type == "group" && msg.senderId != currentUserId) userMap[msg.senderId]?.displayName else null,
                        reactions = msgReactions,
                        onMediaClick = { onOpenMedia(msg) },
                        onRetryClick = { onRetryMessage(msg.id) },
                        onLongPress = { selectedMsgForMenu = msg },
                    )
                    val nextOlder = messages.getOrNull(index + 1)
                    if (nextOlder == null || !isSameDay(msg.createdAt, nextOlder.createdAt)) {
                        DateSeparatorChip(msg.createdAt)
                    }
                }
                if (messages.size >= 50) {
                    item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = onLoadOlder) {
                                Text(stringResource(R.string.chat_load_older))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAttachSheet) {
        ModalBottomSheet(onDismissRequest = { showAttachSheet = false }) {
            Column(modifier = Modifier.padding(bottom = Spacing.lg)) {
                ListItem(
                    leadingContent = { Icon(Icons.Default.PhotoLibrary, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.chat_attach_photo)) },
                    modifier = Modifier.clickable {
                        showAttachSheet = false
                        mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                )
                ListItem(
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.chat_attach_document)) },
                    modifier = Modifier.clickable {
                        showAttachSheet = false
                        docPicker.launch(arrayOf("*/*"))
                    },
                )
                ListItem(
                    leadingContent = { Icon(Icons.Default.Mic, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.chat_attach_voice)) },
                    modifier = Modifier.clickable {
                        showAttachSheet = false
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (granted) onStartRecording() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                )
            }
        }
    }

    selectedMsgForMenu?.let { msg ->
        ModalBottomSheet(onDismissRequest = { selectedMsgForMenu = null }) {
            Column(modifier = Modifier.padding(Spacing.md)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = Spacing.sm),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    listOf("👍", "❤️", "😂", "🔥", "🔒").forEach { emoji ->
                        TextButton(onClick = {
                            onReactMessage(msg.id, emoji)
                            selectedMsgForMenu = null
                        }) {
                            Text(emoji, style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.chat_msg_reply)) },
                    modifier = Modifier.clickable {
                        replyTarget = msg
                        selectedMsgForMenu = null
                    },
                )
                if (msg.senderId == currentUserId && msg.type == "text" && msg.deletedAt == null) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.chat_msg_edit)) },
                        modifier = Modifier.clickable {
                            editTarget = msg
                            composerText = msg.plaintextText
                            selectedMsgForMenu = null
                        },
                    )
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.chat_msg_delete_me)) },
                    modifier = Modifier.clickable {
                        onDeleteForMe(msg.id)
                        selectedMsgForMenu = null
                    },
                )
                if (msg.senderId == currentUserId && msg.deletedAt == null) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.chat_msg_delete_everyone)) },
                        modifier = Modifier.clickable {
                            onDeleteForEveryone(msg.id)
                            selectedMsgForMenu = null
                        },
                    )
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.chat_msg_report)) },
                    modifier = Modifier.clickable {
                        showReportDialog = msg.senderId to msg.id
                        selectedMsgForMenu = null
                    },
                )
            }
        }
    }

    if (showCallDialog) {
        AlertDialog(
            onDismissRequest = { showCallDialog = false },
            title = { Text(stringResource(R.string.chat_call_placeholder_title)) },
            text = { Text(stringResource(R.string.chat_call_placeholder_body)) },
            confirmButton = {
                TextButton(onClick = { showCallDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    if (micNotice) {
        AlertDialog(
            onDismissRequest = { micNotice = false },
            title = { Text(stringResource(R.string.chat_attach_voice)) },
            text = { Text(stringResource(R.string.chat_mic_permission_needed)) },
            confirmButton = {
                TextButton(onClick = { micNotice = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }

    showReportDialog?.let { (targetUid, msgId) ->
        AlertDialog(
            onDismissRequest = { showReportDialog = null },
            title = { Text(stringResource(R.string.chat_menu_report)) },
            text = {
                OutlinedTextField(
                    value = reportReason,
                    onValueChange = { reportReason = it },
                    label = { Text(stringResource(R.string.chat_msg_report)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (reportReason.isNotBlank()) {
                        onReportMetadata(targetUid, msgId, reportReason.trim())
                        reportReason = ""
                        showReportDialog = null
                    }
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showReportDialog = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private fun isSameDay(t1: Long, t2: Long): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = t1 }
    val c2 = Calendar.getInstance().apply { timeInMillis = t2 }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}
