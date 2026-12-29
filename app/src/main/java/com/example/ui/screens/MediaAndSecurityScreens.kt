package com.example.ui.screens

import android.content.Intent
import android.media.MediaPlayer
import android.widget.VideoView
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ChatEntity
import com.example.data.local.MessageEntity
import com.example.data.local.SafetyNumberEntity
import com.example.data.local.UserEntity
import com.example.ui.components.AvatarCircle
import com.example.ui.components.QrCodeImage
import com.example.ui.components.SecurityStatusBadge
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.Spacing
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    message: MessageEntity?,
    onDecryptMedia: suspend (MessageEntity) -> File?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var decryptedFile by remember { mutableStateOf<File?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isAudioPlaying by remember { mutableStateOf(false) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    LaunchedEffect(message?.id) {
        if (message != null) {
            isLoading = true
            decryptedFile = onDecryptMedia(message)
            isLoading = false
        } else {
            isLoading = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { mediaPlayer?.release() }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(message?.fileName ?: stringResource(R.string.media_viewer_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("media_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    val file = decryptedFile
                    if (file != null && file.exists()) {
                        IconButton(onClick = {
                            runCatching {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, message?.mime ?: "*/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(intent)
                            }
                        }) {
                            Icon(Icons.Default.OpenInNew, contentDescription = stringResource(R.string.action_open))
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(Spacing.md),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isLoading -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(Spacing.sm))
                        Text(stringResource(R.string.media_viewer_decrypting))
                    }
                }
                decryptedFile == null || !decryptedFile!!.exists() -> {
                    Text(stringResource(R.string.media_viewer_error), color = MaterialTheme.colorScheme.error)
                }
                message?.type == "image" -> {
                    AsyncImage(
                        model = decryptedFile,
                        contentDescription = message.fileName ?: "Image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                message?.type == "video" -> {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoPath(decryptedFile!!.absolutePath)
                                start()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                    )
                }
                message?.type == "audio" -> {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(Spacing.lg),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(R.string.chat_media_audio), style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(Spacing.md))
                            Button(onClick = {
                                if (isAudioPlaying) {
                                    mediaPlayer?.pause()
                                    isAudioPlaying = false
                                } else {
                                    if (mediaPlayer == null) {
                                        mediaPlayer = MediaPlayer().apply {
                                            setDataSource(decryptedFile!!.absolutePath)
                                            prepare()
                                            setOnCompletionListener { isAudioPlaying = false }
                                        }
                                    }
                                    mediaPlayer?.start()
                                    isAudioPlaying = true
                                }
                            }) {
                                Icon(if (isAudioPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(Spacing.xs))
                                Text(stringResource(if (isAudioPlaying) R.string.media_viewer_pause else R.string.media_viewer_play))
                            }
                        }
                    }
                }
                else -> {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(Spacing.lg),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, modifier = Modifier.size(56.dp))
                            Spacer(Modifier.height(Spacing.sm))
                            Text(decryptedFile!!.name, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(Spacing.md))
                            Button(onClick = {
                                runCatching {
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", decryptedFile!!)
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, message?.mime ?: "*/*")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                }
                            }) {
                                Text(stringResource(R.string.action_open))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafetyNumberScreen(
    peerName: String,
    peerUid: String,
    safetyNumber: SafetyNumberEntity?,
    securityCodeChanged: Boolean,
    onRefresh: () -> Unit,
    onSetVerified: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(peerUid) { onRefresh() }
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_security_shield) else null
    val digits = safetyNumber?.safetyNumber ?: "00000 00000 00000 00000 00000 00000 00000 00000 00000 00000 00000 00000"
    val qrData = "chatwave://verify?uid=$peerUid&fp=${digits.replace(" ", "")}"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.security_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("safety_back_button")) {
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
                .verticalScroll(rememberScrollState())
                .padding(Spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AsyncImage(
                model = R.drawable.img_security_shield,
                contentDescription = stringResource(R.string.security_title),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(110.dp)
                    .clip(MaterialTheme.shapes.large),
            )
            Spacer(Modifier.height(Spacing.md))
            SecurityStatusBadge(verified = safetyNumber?.verified == true, securityCodeChanged = securityCodeChanged)
            Spacer(Modifier.height(Spacing.sm))

            if (securityCodeChanged) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Spacing.xs),
                ) {
                    Row(modifier = Modifier.padding(Spacing.sm), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Warning, contentDescription = null)
                        Text(stringResource(R.string.security_changed_warning, peerName), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Text(
                text = stringResource(R.string.security_subtitle, peerName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.md))
            QrCodeImage(content = qrData, size = 180.dp)
            Spacer(Modifier.height(Spacing.md))

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = digits,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(Spacing.md),
                )
            }
            Spacer(Modifier.height(Spacing.md))
            Text(
                text = stringResource(R.string.security_protocol_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.lg))

            if (safetyNumber?.verified == true) {
                OutlinedButton(
                    onClick = { onSetVerified(false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unverify_safety_button"),
                ) {
                    Text(stringResource(R.string.security_reset_verification))
                }
            } else {
                Button(
                    onClick = { onSetVerified(true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verify_safety_button"),
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null)
                    Spacer(Modifier.width(Spacing.xs))
                    Text(stringResource(R.string.security_mark_verified))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoScreen(
    chat: ChatEntity?,
    users: List<UserEntity>,
    currentUserId: String,
    onUpdateMembers: (List<String>, List<String>) -> Unit,
    onBack: () -> Unit,
) {
    val members = remember(chat?.membersJson) {
        chat?.membersJson?.removeSurrounding("[", "]")?.split(",")
            ?.map { it.trim().trim('"') }?.filter { it.isNotBlank() } ?: emptyList()
    }
    val admins = remember(chat?.adminsJson) {
        chat?.adminsJson?.removeSurrounding("[", "]")?.split(",")
            ?.map { it.trim().trim('"') }?.filter { it.isNotBlank() } ?: emptyList()
    }
    val amGroupAdmin = currentUserId in admins
    val userMap = remember(users) { users.associateBy { it.uid } }
    val nonMembers = remember(users, members) { users.filter { it.uid !in members } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(chat?.title ?: stringResource(R.string.group_info_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(Spacing.md),
        ) {
            item {
                Text(stringResource(R.string.group_info_members), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(Spacing.xs))
            }
            items(members, key = { it }) { uid ->
                val u = userMap[uid]
                ListItem(
                    leadingContent = { AvatarCircle(u?.displayName ?: uid, u?.photoUrl, u?.isOnline == true, size = 40.dp) },
                    headlineContent = { Text(u?.displayName ?: uid) },
                    supportingContent = { if (uid in admins) Text(stringResource(R.string.group_info_admin_badge), color = MaterialTheme.colorScheme.primary) },
                    trailingContent = if (amGroupAdmin && uid != currentUserId) {
                        {
                            Row {
                                if (uid !in admins) {
                                    TextButton(onClick = { onUpdateMembers(members, admins + uid) }) {
                                        Text(stringResource(R.string.group_info_make_admin))
                                    }
                                }
                                TextButton(onClick = { onUpdateMembers(members - uid, admins - uid) }) {
                                    Text(stringResource(R.string.group_info_remove_member), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    } else null,
                )
            }
            if (amGroupAdmin && nonMembers.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(Spacing.md))
                    Text(stringResource(R.string.group_info_add_member), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(nonMembers, key = { "add_${it.uid}" }) { u ->
                    ListItem(
                        leadingContent = { AvatarCircle(u.displayName, u.photoUrl, u.isOnline, size = 36.dp) },
                        headlineContent = { Text(u.displayName) },
                        trailingContent = {
                            TextButton(onClick = { onUpdateMembers(members + u.uid, admins) }) {
                                Text(stringResource(R.string.group_info_add_member))
                            }
                        },
                    )
                }
            }
        }
    }
}
