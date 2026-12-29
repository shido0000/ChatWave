package com.example.ui.components

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.MessageEntity
import com.example.ui.theme.ChatWaveTheme
import com.example.ui.theme.LocalChatWaveColors
import com.example.ui.theme.Spacing
import com.example.ui.theme.ThemeMode
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun AvatarCircle(
    name: String,
    photoUrl: String?,
    isOnline: Boolean = false,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalChatWaveColors.current
    Box(modifier = modifier.size(size)) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            if (!photoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = photoUrl,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = name.trim().take(2).uppercase().ifBlank { "CW" },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        if (isOnline) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(semantic.onlineDot),
            )
        }
    }
}

@Composable
fun SyncStatusBanner(
    isOnline: Boolean,
    firebaseAvailable: Boolean,
    pendingCount: Int,
) {
    if (isOnline && firebaseAvailable && pendingCount == 0) return
    val text = when {
        !isOnline -> stringResource(R.string.offline_banner)
        !firebaseAvailable -> stringResource(R.string.firebase_unavailable_banner)
        else -> stringResource(R.string.sync_status_pending, pendingCount)
    }
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Icon(
                imageVector = Icons.Default.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(text = text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun SecurityStatusBadge(
    verified: Boolean,
    securityCodeChanged: Boolean = false,
) {
    val semantic = LocalChatWaveColors.current
    val (bg, fg, icon, label) = when {
        securityCodeChanged -> Quad(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Default.Warning,
            stringResource(R.string.chat_security_code_changed),
        )
        verified -> Quad(
            semantic.verifiedGreen.copy(alpha = 0.14f),
            semantic.verifiedGreen,
            Icons.Default.VerifiedUser,
            stringResource(R.string.chat_verified_badge),
        )
        else -> Quad(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Default.Lock,
            stringResource(R.string.chat_unverified_badge),
        )
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = bg,
        contentColor = fg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun DateSeparatorChip(timestampMs: Long) {
    val label = remember(timestampMs) {
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(timestampMs))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
            tonalElevation = 1.dp,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: MessageEntity,
    isMine: Boolean,
    senderName: String?,
    reactions: List<String>,
    onMediaClick: () -> Unit,
    onRetryClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val semantic = LocalChatWaveColors.current
    val bubbleColor = if (isMine) semantic.sentBubble else semantic.receivedBubble
    val contentColor = if (isMine) semantic.onSentBubble else semantic.onReceivedBubble
    val shape = if (isMine) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 4.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    }
    val timeText = remember(message.createdAt) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(message.createdAt))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.sm, vertical = 3.dp),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = shape,
            color = bubbleColor,
            contentColor = contentColor,
            tonalElevation = 1.dp,
            modifier = Modifier
                .widthIn(min = 96.dp, max = 310.dp)
                .combinedClickable(
                    onClick = {
                        if (message.status == "failed" && isMine) onRetryClick()
                        else if (message.type != "text" && message.deletedAt == null) onMediaClick()
                    },
                    onLongClick = onLongPress,
                ),
        ) {
            Column(modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                if (!isMine && !senderName.isNullOrBlank()) {
                    Text(
                        text = senderName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (!message.replyPreview.isNullOrBlank() && message.deletedAt == null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Text(
                            text = message.replyPreview,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(Spacing.xs),
                        )
                    }
                }

                if (message.deletedAt != null) {
                    Text(
                        text = stringResource(R.string.chat_deleted_for_everyone),
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                        color = contentColor.copy(alpha = 0.7f),
                    )
                } else {
                    when (message.type) {
                        "image" -> {
                            val previewModel = message.localMediaPath?.let(::File) ?: message.localThumbnailPath?.let(::File)
                            if (previewModel != null && previewModel.exists()) {
                                AsyncImage(
                                    model = previewModel,
                                    contentDescription = stringResource(R.string.chat_media_image),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .clip(MaterialTheme.shapes.small),
                                )
                            } else {
                                MediaChipRow(Icons.Default.PlayCircleFilled, stringResource(R.string.chat_media_image))
                            }
                            if (message.plaintextText.isNotBlank() && message.plaintextText != message.fileName) {
                                Spacer(Modifier.height(4.dp))
                                Text(message.plaintextText, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        "video" -> {
                            MediaChipRow(
                                icon = Icons.Default.PlayCircleFilled,
                                label = message.fileName ?: stringResource(R.string.chat_media_video),
                            )
                        }
                        "audio" -> {
                            val secs = (message.durationMs / 1000L).coerceAtLeast(1L)
                            MediaChipRow(
                                icon = Icons.Default.GraphicEq,
                                label = "${stringResource(R.string.chat_media_audio)} (${secs}s)",
                            )
                        }
                        "document" -> {
                            MediaChipRow(
                                icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                                label = message.fileName ?: stringResource(R.string.chat_media_document),
                            )
                        }
                        else -> {
                            Text(text = message.plaintextText, style = MaterialTheme.typography.bodyLarge)
                        }
                    }

                    if (message.type != "text" && message.uploadProgress in 1..99) {
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { message.uploadProgress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(R.string.chat_upload_progress, message.uploadProgress),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (message.editedAt != null && message.deletedAt == null) {
                        Text(
                            text = stringResource(R.string.chat_edited_tag),
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.7f),
                        )
                    }
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.72f),
                    )
                    if (isMine) {
                        MessageStatusTicks(status = message.status)
                    }
                }
            }
        }

        if (reactions.isNotEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Text(
                    text = reactions.joinToString(" "),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = Spacing.xs, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MediaChipRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = Modifier.padding(vertical = 4.dp),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(28.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun MessageStatusTicks(status: String) {
    val semantic = LocalChatWaveColors.current
    when (status) {
        "sending" -> Icon(
            Icons.Default.Schedule,
            contentDescription = stringResource(R.string.chat_status_sending),
            modifier = Modifier.size(14.dp),
        )
        "sent" -> Icon(
            Icons.Default.Done,
            contentDescription = stringResource(R.string.chat_status_sent),
            modifier = Modifier.size(14.dp),
        )
        "delivered" -> Icon(
            Icons.Default.DoneAll,
            contentDescription = stringResource(R.string.chat_status_delivered),
            modifier = Modifier.size(15.dp),
        )
        "read" -> Icon(
            Icons.Default.DoneAll,
            contentDescription = stringResource(R.string.chat_status_read),
            tint = semantic.readTickBlue,
            modifier = Modifier.size(15.dp),
        )
        else -> Icon(
            Icons.Default.ErrorOutline,
            contentDescription = stringResource(R.string.chat_status_failed),
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
fun EmptyStateView(
    drawableRes: Int,
    title: String,
    subtitle: String,
    ctaLabel: String? = null,
    onCtaClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val previewPainter = if (LocalInspectionMode.current) painterResource(drawableRes) else null
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AsyncImage(
            model = drawableRes,
            contentDescription = title,
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(180.dp)
                .clip(MaterialTheme.shapes.large),
        )
        Spacer(Modifier.height(Spacing.md))
        Text(text = title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        if (ctaLabel != null && onCtaClick != null) {
            Spacer(Modifier.height(Spacing.md))
            Button(onClick = onCtaClick) {
                Text(ctaLabel)
            }
        }
    }
}

@Composable
fun QrCodeImage(
    content: String,
    size: Dp = 180.dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(content) {
        runCatching {
            val px = 384
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, px, px)
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.RGB_565)
            for (x in 0 until px) {
                for (y in 0 until px) {
                    bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                }
            }
            bmp
        }.getOrNull()
    }
    if (bitmap != null) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = androidx.compose.ui.graphics.Color.White,
            tonalElevation = 2.dp,
            modifier = modifier.size(size),
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.security_qr_caption),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(Spacing.xs),
            )
        }
    }
}

@Preview(showBackground = true, name = "Message Bubbles Light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Message Bubbles Dark")
@Composable
private fun MessageBubblesPreview() {
    ChatWaveTheme(themeMode = ThemeMode.SYSTEM) {
        Column(modifier = Modifier.padding(Spacing.sm)) {
            SecurityStatusBadge(verified = true)
            Spacer(Modifier.height(8.dp))
            MessageBubble(
                message = MessageEntity(
                    compositeId = "1",
                    id = "1",
                    ownerUid = "u1",
                    chatId = "c1",
                    senderId = "u2",
                    type = "text",
                    plaintextText = "Hey! Keys verified via X3DH.",
                    ciphertext = "",
                    nonce = "",
                    ratchetHeader = "",
                    createdAt = System.currentTimeMillis(),
                ),
                isMine = false,
                senderName = "Sofia",
                reactions = listOf("🔒", "👍"),
                onMediaClick = {},
                onRetryClick = {},
                onLongPress = {},
            )
            MessageBubble(
                message = MessageEntity(
                    compositeId = "2",
                    id = "2",
                    ownerUid = "u1",
                    chatId = "c1",
                    senderId = "u1",
                    type = "text",
                    plaintextText = "Awesome, Double Ratchet is active!",
                    ciphertext = "",
                    nonce = "",
                    ratchetHeader = "",
                    createdAt = System.currentTimeMillis(),
                    status = "read",
                ),
                isMine = true,
                senderName = null,
                reactions = emptyList(),
                onMediaClick = {},
                onRetryClick = {},
                onLongPress = {},
            )
        }
    }
}
