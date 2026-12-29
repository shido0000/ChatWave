package com.example.ui.state

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppPreferences
import com.example.data.local.ChatEntity
import com.example.data.local.EntitlementEntity
import com.example.data.local.MessageEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.ReactionEntity
import com.example.data.local.ReportEntity
import com.example.data.local.SafetyNumberEntity
import com.example.data.local.UserEntity
import com.example.data.repository.AdminBackupManager
import com.example.data.repository.ChatWaveRepository
import com.example.payments.PaymentProvider
import com.example.payments.PremiumPlan
import com.example.ui.theme.ThemeMode
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    val currentUserId: String,
    private val appContext: Context,
    private val repository: ChatWaveRepository,
    private val adminManager: AdminBackupManager,
    private val preferences: PreferencesManager,
    val paymentProvider: PaymentProvider,
) : ViewModel() {

    val appPreferences: StateFlow<AppPreferences> = preferences.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppPreferences())

    val currentUser: StateFlow<UserEntity?> = repository.observeUser(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val allUsers: StateFlow<List<UserEntity>> = repository.observeUsers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val chatsState: StateFlow<UiState<List<ChatEntity>>> = repository.observeChats(currentUserId)
        .map<List<ChatEntity>, UiState<List<ChatEntity>>> { UiState.Success(it) }
        .catch { err ->
            if (err is CancellationException) throw err
            emit(UiState.Error(err.localizedMessage ?: "Failed to load chats"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val pendingOutboxCount: StateFlow<Int> = repository.observePendingOutboxCount(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    val firebaseAvailable: StateFlow<Boolean> = repository.firebaseAvailable
    val typingPeers: StateFlow<Map<String, List<String>>> = repository.typingPeers

    val isAdmin: StateFlow<Boolean> = adminManager.observeIsAdmin(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    val isPremiumOrAdmin: StateFlow<Boolean> = adminManager.observeHasPremiumOrAdmin(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    val entitlements: StateFlow<List<EntitlementEntity>> = adminManager.observeEntitlements(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val reports: StateFlow<List<ReportEntity>> = adminManager.observeReports(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val adminLogs: StateFlow<List<String>> = adminManager.adminLogs
    val pinUnlocked: StateFlow<Boolean> = adminManager.pinUnlocked

    private val activeChatId = MutableStateFlow<String?>(null)
    private val messagePageLimit = MutableStateFlow(50)
    private var chatListener: ListenerRegistration? = null

    val activeChat: StateFlow<ChatEntity?> = activeChatId.flatMapLatest { id ->
        if (id == null) flowOf(null) else repository.observeChat(currentUserId, id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val activeMessages: StateFlow<List<MessageEntity>> = activeChatId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList())
        else messagePageLimit.flatMapLatest { limit -> repository.observeMessages(currentUserId, id, limit) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeReactions: StateFlow<List<ReactionEntity>> = activeChatId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeReactions(currentUserId, id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isRecordingVoice = MutableStateFlow(false)
    val isRecordingVoice: StateFlow<Boolean> = _isRecordingVoice.asStateFlow()

    private val _recordingSeconds = MutableStateFlow(0)
    val recordingSeconds: StateFlow<Int> = _recordingSeconds.asStateFlow()

    private var mediaRecorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordingStartMs: Long = 0L

    init {
        repository.startRealtimeSync(currentUserId, viewModelScope)
        viewModelScope.launch {
            repository.flushOutbox(currentUserId)
        }
        // Periodic online presence heartbeat
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                repository.updatePresence(currentUserId, true)
                delay(45_000L)
            }
        }
    }

    fun bootstrapUser(displayName: String, photoUrl: String, about: String, email: String?, language: String, themeMode: String) {
        viewModelScope.launch {
            repository.bootstrapUserAndKeys(currentUserId, displayName, photoUrl, about, email, language, themeMode)
            preferences.markOnboardingCompleted(currentUserId)
            preferences.setLanguageTag(language)
            preferences.setThemeMode(ThemeMode.fromStorage(themeMode))
        }
    }

    fun openChat(chatId: String) {
        if (activeChatId.value == chatId) return
        activeChatId.value = chatId
        messagePageLimit.value = 50
        chatListener?.remove()
        chatListener = repository.observeChatRealtime(currentUserId, chatId, viewModelScope)
        viewModelScope.launch {
            repository.markChatRead(currentUserId, chatId)
        }
    }

    fun loadMoreMessages() {
        messagePageLimit.value += 50
    }

    fun closeActiveChat() {
        chatListener?.remove()
        chatListener = null
        activeChatId.value = null
    }

    suspend fun createOrOpenDirectChat(peerUid: String): Result<ChatEntity> =
        repository.createOrOpenDirectChat(currentUserId, peerUid)

    suspend fun createGroupChat(title: String, memberUids: List<String>): Result<ChatEntity> =
        repository.createGroupChat(currentUserId, title, memberUids, isPremiumOrAdmin.value)

    fun sendText(chatId: String, text: String, replyTo: MessageEntity?) {
        if (text.isBlank()) return
        viewModelScope.launch {
            repository.sendTextMessage(currentUserId, chatId, text, replyTo)
            repository.setTypingStatus(currentUserId, chatId, false)
        }
    }

    fun sendMediaUri(chatId: String, uri: Uri, mediaType: String, caption: String = "") {
        viewModelScope.launch {
            val res = repository.sendMediaMessage(currentUserId, chatId, uri = uri, recordedFile = null, mediaType = mediaType, caption = caption)
            if (res.isFailure) {
                _toastMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to attach media"
            }
        }
    }

    fun startVoiceRecording(chatId: String) {
        if (_isRecordingVoice.value) return
        try {
            val dir = File(appContext.cacheDir, "voice_notes").apply { mkdirs() }
            val outFile = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(96000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            recordingFile = outFile
            recordingStartMs = System.currentTimeMillis()
            _isRecordingVoice.value = true
            _recordingSeconds.value = 0
            viewModelScope.launch {
                while (_isRecordingVoice.value) {
                    delay(1000L)
                    _recordingSeconds.value = ((System.currentTimeMillis() - recordingStartMs) / 1000L).toInt()
                }
            }
        } catch (e: Exception) {
            Log.e("VoiceRecorder", "Failed to start recording", e)
            _isRecordingVoice.value = false
            _toastMessage.value = e.localizedMessage ?: "Unable to record audio"
        }
    }

    fun stopAndSendVoiceRecording(chatId: String, cancel: Boolean = false) {
        val recorder = mediaRecorder
        val file = recordingFile
        val duration = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(1000L)
        mediaRecorder = null
        recordingFile = null
        _isRecordingVoice.value = false
        _recordingSeconds.value = 0

        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }

        if (cancel || file == null || !file.exists()) {
            file?.delete()
            return
        }
        viewModelScope.launch {
            repository.sendMediaMessage(
                ownerUid = currentUserId,
                chatId = chatId,
                uri = null,
                recordedFile = file,
                mediaType = "audio",
                caption = "Voice note",
                durationMs = duration,
            )
        }
    }

    fun setTyping(chatId: String, typing: Boolean) {
        viewModelScope.launch {
            repository.setTypingStatus(currentUserId, chatId, typing)
        }
    }

    fun retryMessage(messageId: String) {
        viewModelScope.launch { repository.retryFailedMessage(currentUserId, messageId) }
    }

    fun editMessage(chatId: String, messageId: String, newText: String) {
        viewModelScope.launch { repository.editMessage(currentUserId, chatId, messageId, newText) }
    }

    fun deleteForMe(messageId: String) {
        viewModelScope.launch { repository.deleteMessageForMe(currentUserId, messageId) }
    }

    fun deleteForEveryone(chatId: String, messageId: String) {
        viewModelScope.launch { repository.deleteMessageForEveryone(currentUserId, chatId, messageId) }
    }

    fun toggleReaction(chatId: String, messageId: String, emoji: String) {
        viewModelScope.launch { repository.toggleReaction(currentUserId, chatId, messageId, emoji) }
    }

    fun reportMetadata(targetUid: String, chatId: String, messageId: String?, reason: String) {
        viewModelScope.launch {
            repository.submitReport(currentUserId, targetUid, chatId, messageId, reason)
            _toastMessage.value = "Report submitted (metadata only)"
        }
    }

    suspend fun decryptMedia(message: MessageEntity): File? = repository.decryptMediaForViewer(currentUserId, message)

    fun observeSafetyNumber(peerUid: String): Flow<SafetyNumberEntity?> = repository.observeSafetyNumber(currentUserId, peerUid)

    fun refreshSafetyNumber(peerUid: String) {
        viewModelScope.launch { repository.refreshSafetyNumber(currentUserId, peerUid) }
    }

    fun setSafetyVerified(peerUid: String, verified: Boolean) {
        viewModelScope.launch { repository.setSafetyNumberVerified(currentUserId, peerUid, verified) }
    }

    fun manageGroupMembers(chatId: String, members: List<String>, admins: List<String>) {
        viewModelScope.launch { repository.manageGroupMembers(currentUserId, chatId, members, admins) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferences.setThemeMode(mode)
            repository.updateProfilePreferences(currentUserId, themeMode = mode.storageValue)
        }
    }

    fun setLanguage(tag: String) {
        viewModelScope.launch {
            preferences.setLanguageTag(tag)
            repository.updateProfilePreferences(currentUserId, language = tag)
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
    }

    fun updateProfile(displayName: String, about: String) {
        viewModelScope.launch {
            repository.updateProfilePreferences(currentUserId, displayName = displayName, about = about)
            _toastMessage.value = "Profile updated"
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setNotificationsEnabled(enabled) }
    }

    fun setShowSenderInNotifications(show: Boolean) {
        viewModelScope.launch { preferences.setShowSenderInNotifications(show) }
    }

    fun purchasePlan(plan: PremiumPlan) {
        viewModelScope.launch {
            val res = adminManager.purchasePlan(currentUserId, plan)
            _toastMessage.value = if (res.isSuccess) {
                "Activated ${plan.id.uppercase()} (${res.getOrNull()?.paypalOrderId})"
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Purchase failed"
            }
        }
    }

    fun restorePurchases() {
        viewModelScope.launch {
            val res = adminManager.restorePurchases(currentUserId)
            val count = res.getOrNull() ?: 0
            _toastMessage.value = if (count > 0) "Restored $count purchase(s)" else "No active purchases found"
        }
    }

    suspend fun exportMetadataJson(): String = adminManager.exportMetadataBackup(currentUserId)

    fun importMetadataJson(raw: String) {
        viewModelScope.launch {
            val res = adminManager.importMetadataBackup(currentUserId, raw)
            _toastMessage.value = if (res.isSuccess) "Imported ${res.getOrNull()} chats" else "Import failed"
        }
    }

    fun exportEncryptedKeyBackup(passphrase: String): Result<String> =
        adminManager.exportEncryptedKeysBackup(currentUserId, passphrase)

    fun importEncryptedKeyBackup(rawJson: String, passphrase: String) {
        val res = adminManager.importEncryptedKeysBackup(currentUserId, rawJson, passphrase)
        _toastMessage.value = if (res.isSuccess) "E2EE keys restored" else "Invalid passphrase or backup"
    }

    // Admin actions
    suspend fun verifyAdminPin(pin: String): Boolean = adminManager.verifyAdminPin(currentUserId, pin)

    fun changeAdminPin(newPin: String) {
        viewModelScope.launch {
            val res = adminManager.changeAdminPin(newPin)
            _toastMessage.value = if (res.isSuccess) "Admin PIN updated" else res.exceptionOrNull()?.localizedMessage
        }
    }

    fun simulateIncomingMessage(chatId: String, senderName: String, text: String) {
        viewModelScope.launch {
            val res = adminManager.simulateIncomingEncryptedMessage(currentUserId, chatId, senderName, text)
            if (res.isFailure) _toastMessage.value = res.exceptionOrNull()?.localizedMessage
        }
    }

    fun adminCreateUser(name: String, about: String, role: String) {
        viewModelScope.launch { adminManager.adminCreateManagedUser(name, about, role) }
    }

    fun adminDeleteUser(uid: String) {
        viewModelScope.launch { adminManager.adminDeleteUser(uid) }
    }

    fun adminSoftDeleteChat(chatId: String) {
        viewModelScope.launch { adminManager.adminModerateChatDelete(currentUserId, chatId) }
    }

    fun adminResolveReport(report: ReportEntity) {
        viewModelScope.launch { adminManager.adminResolveReport(currentUserId, report) }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    suspend fun prepareForSignOut() {
        chatListener?.remove()
        chatListener = null
        repository.stopRealtimeSync()
        repository.updatePresence(currentUserId, false)
    }

    override fun onCleared() {
        super.onCleared()
        chatListener?.remove()
        repository.stopRealtimeSync()
        runCatching { mediaRecorder?.release() }
    }
}
