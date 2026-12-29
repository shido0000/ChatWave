package com.example.notifications

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class ChatWaveMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed for uid=${Firebase.auth.currentUser?.uid}")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        // E2EE privacy guarantee: FCM payload only contains chatId and optional senderDisplayName (no plaintext)
        val chatId = message.data["chatId"] ?: return
        val senderName = message.data["senderDisplayName"]
        NotificationHelper.showEncryptedMessageNotification(
            context = applicationContext,
            chatId = chatId,
            senderDisplayName = senderName,
            showSenderName = true,
        )
    }

    private companion object {
        const val TAG = "ChatWaveFCM"
    }
}
