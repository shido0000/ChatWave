package com.example.ui.navigation

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.data.local.AppPreferences
import com.example.data.remote.GoogleAuthHelper
import com.example.data.remote.authStateFlow
import com.example.data.sync.OutboxSyncWorker
import com.example.di.AppContainer
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.AuthSignInScreen
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsListScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.GroupInfoScreen
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.NewChatGroupScreen
import com.example.ui.screens.ProfileSetupScreen
import com.example.ui.screens.SafetyNumberScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.state.MainViewModel
import com.example.ui.state.UiState
import com.example.ui.theme.ChatWaveTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object RouteChats

@Serializable
data object RouteContacts

@Serializable
data object RouteSettings

@Serializable
data object RouteNewChat

@Serializable
data class RouteChatDetail(val chatId: String)

@Serializable
data class RouteMediaViewer(val messageId: String)

@Serializable
data class RouteSafetyNumber(
    val peerUid: String,
    val peerName: String,
    val securityCodeChanged: Boolean,
)

@Serializable
data class RouteGroupInfo(val chatId: String)

@Serializable
data object RouteAdmin

@Composable
fun ChatWaveAppRoot(
    container: AppContainer,
    initialChatId: String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appPrefs by container.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferences())
    val authUser by Firebase.auth.authStateFlow().collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    ChatWaveTheme(themeMode = appPrefs.themeMode) {
        val currentUser = authUser
        if (currentUser == null) {
            AuthSignInScreen(
                selectedTheme = appPrefs.themeMode,
                selectedLang = appPrefs.languageTag,
                onSelectTheme = { mode -> scope.launch { container.preferences.setThemeMode(mode) } },
                onSelectLanguage = { tag -> scope.launch { container.preferences.setLanguageTag(tag) } },
                onAuthSuccess = {},
            )
        } else {
            key(currentUser.uid) {
                val viewModel: MainViewModel = viewModel(
                    key = currentUser.uid,
                    factory = viewModelFactory {
                        initializer {
                            MainViewModel(
                                currentUserId = currentUser.uid,
                                appContext = context.applicationContext,
                                repository = container.repository,
                                adminManager = container.adminBackupManager,
                                preferences = container.preferences,
                                paymentProvider = container.paymentProvider,
                            )
                        }
                    },
                )

                val profile by viewModel.currentUser.collectAsStateWithLifecycle()
                val needsSetup = appPrefs.onboardingCompletedUid != currentUser.uid && profile == null
                val defaultAbout = stringResource(R.string.auth_about_default)

                LaunchedEffect(profile?.uid) {
                    if (profile != null && appPrefs.onboardingCompletedUid != currentUser.uid) {
                        container.preferences.markOnboardingCompleted(currentUser.uid)
                    }
                }

                if (needsSetup) {
                    ProfileSetupScreen(
                        initialName = currentUser.displayName ?: currentUser.email?.substringBefore("@") ?: "ChatWave User",
                        initialAbout = defaultAbout,
                        selectedLanguage = appPrefs.languageTag,
                        selectedTheme = appPrefs.themeMode,
                        onSelectLanguage = { tag -> viewModel.setLanguage(tag) },
                        onSelectTheme = { mode -> viewModel.setThemeMode(mode) },
                        onComplete = { name, about ->
                            viewModel.bootstrapUser(
                                displayName = name,
                                photoUrl = currentUser.photoUrl?.toString().orEmpty(),
                                about = about,
                                email = currentUser.email,
                                language = appPrefs.languageTag,
                                themeMode = appPrefs.themeMode.storageValue,
                            )
                        },
                    )
                } else {
                    AuthenticatedChatWaveShell(
                        viewModel = viewModel,
                        appPrefs = appPrefs,
                        initialChatId = initialChatId,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedChatWaveShell(
    viewModel: MainViewModel,
    appPrefs: AppPreferences,
    initialChatId: String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val isOnline = rememberIsOnline(context)

    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val chatsState by viewModel.chatsState.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingOutboxCount.collectAsStateWithLifecycle()
    val firebaseAvailable by viewModel.firebaseAvailable.collectAsStateWithLifecycle()
    val typingPeers by viewModel.typingPeers.collectAsStateWithLifecycle()
    val activeChat by viewModel.activeChat.collectAsStateWithLifecycle()
    val activeMessages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val activeReactions by viewModel.activeReactions.collectAsStateWithLifecycle()
    val isRecordingVoice by viewModel.isRecordingVoice.collectAsStateWithLifecycle()
    val recordingSeconds by viewModel.recordingSeconds.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val isPremiumOrAdmin by viewModel.isPremiumOrAdmin.collectAsStateWithLifecycle()
    val entitlements by viewModel.entitlements.collectAsStateWithLifecycle()
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val adminLogs by viewModel.adminLogs.collectAsStateWithLifecycle()
    val pinUnlocked by viewModel.pinUnlocked.collectAsStateWithLifecycle()
    val toastMsg by viewModel.toastMessage.collectAsStateWithLifecycle()

    LaunchedEffect(toastMsg) {
        val msg = toastMsg
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    LaunchedEffect(pendingCount, isOnline) {
        if (pendingCount > 0 && isOnline) {
            OutboxSyncWorker.enqueue(context, viewModel.currentUserId)
        }
    }

    var consumedInitialChatId by remember { mutableStateOf(false) }
    LaunchedEffect(initialChatId) {
        if (!initialChatId.isNullOrBlank() && !consumedInitialChatId) {
            consumedInitialChatId = true
            navController.navigate(RouteChatDetail(initialChatId))
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination
    val showTopLevelNav = currentDest?.hasRoute<RouteChats>() == true ||
        currentDest?.hasRoute<RouteContacts>() == true ||
        currentDest?.hasRoute<RouteSettings>() == true

    val activeChatsList = (chatsState as? UiState.Success)?.data ?: emptyList()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showTopLevelNav && !useRail) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentDest?.hasRoute<RouteChats>() == true,
                            onClick = {
                                navController.navigate(RouteChats) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (currentDest?.hasRoute<RouteChats>() == true) Icons.Filled.Chat else Icons.Outlined.Chat,
                                    contentDescription = stringResource(R.string.nav_chats),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_chats)) },
                            modifier = Modifier.testTag("nav_chats"),
                        )
                        NavigationBarItem(
                            selected = currentDest?.hasRoute<RouteContacts>() == true,
                            onClick = {
                                navController.navigate(RouteContacts) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (currentDest?.hasRoute<RouteContacts>() == true) Icons.Filled.Contacts else Icons.Outlined.Contacts,
                                    contentDescription = stringResource(R.string.nav_contacts),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_contacts)) },
                            modifier = Modifier.testTag("nav_contacts"),
                        )
                        NavigationBarItem(
                            selected = currentDest?.hasRoute<RouteSettings>() == true,
                            onClick = {
                                navController.navigate(RouteSettings) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    if (currentDest?.hasRoute<RouteSettings>() == true) Icons.Filled.Settings else Icons.Outlined.Settings,
                                    contentDescription = stringResource(R.string.nav_settings),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_settings)) },
                            modifier = Modifier.testTag("nav_settings"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (showTopLevelNav && useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        NavigationRailItem(
                            selected = currentDest?.hasRoute<RouteChats>() == true,
                            onClick = {
                                navController.navigate(RouteChats) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.Filled.Chat, contentDescription = stringResource(R.string.nav_chats)) },
                            label = { Text(stringResource(R.string.nav_chats)) },
                            modifier = Modifier.testTag("rail_chats"),
                        )
                        NavigationRailItem(
                            selected = currentDest?.hasRoute<RouteContacts>() == true,
                            onClick = {
                                navController.navigate(RouteContacts) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.Filled.Contacts, contentDescription = stringResource(R.string.nav_contacts)) },
                            label = { Text(stringResource(R.string.nav_contacts)) },
                            modifier = Modifier.testTag("rail_contacts"),
                        )
                        NavigationRailItem(
                            selected = currentDest?.hasRoute<RouteSettings>() == true,
                            onClick = {
                                navController.navigate(RouteSettings) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.nav_settings)) },
                            label = { Text(stringResource(R.string.nav_settings)) },
                            modifier = Modifier.testTag("rail_settings"),
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    NavHost(
                        navController = navController,
                        startDestination = RouteChats,
                    ) {
                        composable<RouteChats> {
                            LaunchedEffect(Unit) { viewModel.closeActiveChat() }
                            ChatsListScreen(
                                chatsState = chatsState,
                                users = allUsers,
                                currentUserId = viewModel.currentUserId,
                                typingPeers = typingPeers,
                                isOnline = isOnline,
                                firebaseAvailable = firebaseAvailable,
                                pendingCount = pendingCount,
                                onOpenChat = { chatId ->
                                    navController.navigate(RouteChatDetail(chatId))
                                },
                                onNewChatClick = {
                                    navController.navigate(RouteNewChat)
                                },
                            )
                        }

                        composable<RouteContacts> {
                            LaunchedEffect(Unit) { viewModel.closeActiveChat() }
                            ContactsScreen(
                                users = allUsers,
                                currentUserId = viewModel.currentUserId,
                                onStartDirectChat = { peerUid ->
                                    scope.launch {
                                        viewModel.createOrOpenDirectChat(peerUid).onSuccess { chat ->
                                            navController.navigate(RouteChatDetail(chat.id))
                                        }
                                    }
                                },
                            )
                        }

                        composable<RouteNewChat> {
                            NewChatGroupScreen(
                                users = allUsers,
                                currentUserId = viewModel.currentUserId,
                                isPremiumOrAdmin = isPremiumOrAdmin,
                                activeGroupCount = activeChatsList.count { it.type == "group" },
                                onBack = { navController.popBackStack() },
                                onStartDirectChat = { peerUid ->
                                    scope.launch {
                                        viewModel.createOrOpenDirectChat(peerUid).onSuccess { chat ->
                                            navController.navigate(RouteChatDetail(chat.id)) {
                                                popUpTo<RouteNewChat> { inclusive = true }
                                            }
                                        }
                                    }
                                },
                                onCreateGroup = { title, memberUids ->
                                    scope.launch {
                                        viewModel.createGroupChat(title, memberUids).onSuccess { chat ->
                                            navController.navigate(RouteChatDetail(chat.id)) {
                                                popUpTo<RouteNewChat> { inclusive = true }
                                            }
                                        }
                                    }
                                },
                            )
                        }

                        composable<RouteChatDetail> { entry ->
                            val route = entry.toRoute<RouteChatDetail>()
                            LaunchedEffect(route.chatId) {
                                viewModel.openChat(route.chatId)
                            }
                            val peerUid = remember(activeChat?.membersJson, viewModel.currentUserId) {
                                activeChat?.membersJson?.removeSurrounding("[", "]")?.split(",")
                                    ?.map { it.trim().trim('"') }
                                    ?.firstOrNull { it.isNotBlank() && it != viewModel.currentUserId }
                            }
                            val safety by remember(peerUid) {
                                if (peerUid != null) viewModel.observeSafetyNumber(peerUid) else flowOf(null)
                            }.collectAsStateWithLifecycle(initialValue = null)

                            ChatDetailScreen(
                                chat = activeChat,
                                messages = activeMessages,
                                reactions = activeReactions,
                                users = allUsers,
                                currentUserId = viewModel.currentUserId,
                                typingUids = typingPeers[route.chatId].orEmpty(),
                                safetyNumber = safety,
                                isRecordingVoice = isRecordingVoice,
                                recordingSeconds = recordingSeconds,
                                onBack = { navController.popBackStack() },
                                onLoadOlder = { viewModel.loadMoreMessages() },
                                onSendText = { text, reply -> viewModel.sendText(route.chatId, text, reply) },
                                onAttachUri = { uri, mediaType -> viewModel.sendMediaUri(route.chatId, uri, mediaType) },
                                onStartRecording = { viewModel.startVoiceRecording(route.chatId) },
                                onStopRecording = { cancel -> viewModel.stopAndSendVoiceRecording(route.chatId, cancel) },
                                onTypingChange = { typing -> viewModel.setTyping(route.chatId, typing) },
                                onEditMessage = { msgId, text -> viewModel.editMessage(route.chatId, msgId, text) },
                                onDeleteForMe = { msgId -> viewModel.deleteForMe(msgId) },
                                onDeleteForEveryone = { msgId -> viewModel.deleteForEveryone(route.chatId, msgId) },
                                onReactMessage = { msgId, emoji -> viewModel.toggleReaction(route.chatId, msgId, emoji) },
                                onRetryMessage = { msgId -> viewModel.retryMessage(msgId) },
                                onOpenMedia = { msg -> navController.navigate(RouteMediaViewer(msg.id)) },
                                onOpenSafety = { targetPeerUid ->
                                    val peerName = allUsers.firstOrNull { it.uid == targetPeerUid }?.displayName
                                        ?: activeChat?.title
                                        ?: targetPeerUid
                                    navController.navigate(
                                        RouteSafetyNumber(
                                            peerUid = targetPeerUid,
                                            peerName = peerName,
                                            securityCodeChanged = activeChat?.securityCodeChanged == true,
                                        ),
                                    )
                                },
                                onOpenGroupInfo = { id -> navController.navigate(RouteGroupInfo(id)) },
                                onReportMetadata = { targetUid, msgId, reason ->
                                    viewModel.reportMetadata(targetUid, route.chatId, msgId, reason)
                                },
                                onSimulateIncoming = { text ->
                                    val sender = activeChat?.title ?: "Encrypted Peer"
                                    viewModel.simulateIncomingMessage(route.chatId, sender, text)
                                },
                            )
                        }

                        composable<RouteMediaViewer> { entry ->
                            val route = entry.toRoute<RouteMediaViewer>()
                            val msg = remember(activeMessages, route.messageId) {
                                activeMessages.firstOrNull { it.id == route.messageId }
                            }
                            MediaViewerScreen(
                                message = msg,
                                onDecryptMedia = { target -> viewModel.decryptMedia(target) },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable<RouteSafetyNumber> { entry ->
                            val route = entry.toRoute<RouteSafetyNumber>()
                            val safety by remember(route.peerUid) {
                                viewModel.observeSafetyNumber(route.peerUid)
                            }.collectAsStateWithLifecycle(initialValue = null)

                            SafetyNumberScreen(
                                peerName = route.peerName,
                                peerUid = route.peerUid,
                                safetyNumber = safety,
                                securityCodeChanged = route.securityCodeChanged,
                                onRefresh = { viewModel.refreshSafetyNumber(route.peerUid) },
                                onSetVerified = { verified -> viewModel.setSafetyVerified(route.peerUid, verified) },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable<RouteGroupInfo> { entry ->
                            val route = entry.toRoute<RouteGroupInfo>()
                            val groupChat = activeChat?.takeIf { it.id == route.chatId }
                                ?: activeChatsList.firstOrNull { it.id == route.chatId }
                            GroupInfoScreen(
                                chat = groupChat,
                                users = allUsers,
                                currentUserId = viewModel.currentUserId,
                                onUpdateMembers = { members, admins ->
                                    viewModel.manageGroupMembers(route.chatId, members, admins)
                                },
                                onBack = { navController.popBackStack() },
                            )
                        }

                        composable<RouteSettings> {
                            LaunchedEffect(Unit) { viewModel.closeActiveChat() }
                            SettingsScreen(
                                user = currentUser,
                                preferences = appPrefs,
                                isAdmin = isAdmin,
                                entitlements = entitlements,
                                paymentProvider = viewModel.paymentProvider,
                                onUpdateProfile = { name, about -> viewModel.updateProfile(name, about) },
                                onSelectTheme = { mode -> viewModel.setThemeMode(mode) },
                                onSelectLanguage = { tag -> viewModel.setLanguage(tag) },
                                onNotificationsChange = { enabled -> viewModel.setNotificationsEnabled(enabled) },
                                onShowSenderChange = { show -> viewModel.setShowSenderInNotifications(show) },
                                onExportMetadataJson = { viewModel.exportMetadataJson() },
                                onImportMetadataJson = { raw -> viewModel.importMetadataJson(raw) },
                                onExportKeysBackup = { pass -> viewModel.exportEncryptedKeyBackup(pass) },
                                onImportKeysBackup = { raw, pass -> viewModel.importEncryptedKeyBackup(raw, pass) },
                                onPurchasePlan = { plan -> viewModel.purchasePlan(plan) },
                                onRestorePurchases = { viewModel.restorePurchases() },
                                onOpenAdmin = { navController.navigate(RouteAdmin) },
                                onSignOut = {
                                    GoogleAuthHelper.signOut(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onBeforeSignOut = { viewModel.prepareForSignOut() },
                                    )
                                },
                            )
                        }

                        composable<RouteAdmin> {
                            AdminScreen(
                                currentUserId = viewModel.currentUserId,
                                pinUnlocked = pinUnlocked,
                                users = allUsers,
                                chats = activeChatsList,
                                reports = reports,
                                logs = adminLogs,
                                onVerifyPin = { pin -> viewModel.verifyAdminPin(pin) },
                                onChangePin = { newPin -> viewModel.changeAdminPin(newPin) },
                                onSimulateIncoming = { chatId, senderName, text ->
                                    viewModel.simulateIncomingMessage(chatId, senderName, text)
                                },
                                onCreateUser = { name, about, role -> viewModel.adminCreateUser(name, about, role) },
                                onDeleteUser = { uid -> viewModel.adminDeleteUser(uid) },
                                onSoftDeleteChat = { chatId -> viewModel.adminSoftDeleteChat(chatId) },
                                onResolveReport = { report -> viewModel.adminResolveReport(report) },
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberIsOnline(context: Context): Boolean {
    val cm = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    var online by remember {
        mutableStateOf(
            cm?.getNetworkCapabilities(cm.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        )
    }

    DisposableEffect(cm) {
        if (cm == null) {
            onDispose {}
        } else {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    online = true
                }

                override fun onLost(network: Network) {
                    online = cm.getNetworkCapabilities(cm.activeNetwork)
                        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                }
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            runCatching { cm.registerNetworkCallback(request, callback) }
            onDispose { runCatching { cm.unregisterNetworkCallback(callback) } }
        }
    }
    return online
}
