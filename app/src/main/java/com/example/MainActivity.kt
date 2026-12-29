package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.ui.navigation.ChatWaveAppRoot

class MainActivity : AppCompatActivity() {
    private var launchChatId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        launchChatId = intent?.getStringExtra("chatId")

        val container = (application as ChatWaveApplication).container
        setContent {
            ChatWaveAppRoot(
                container = container,
                initialChatId = launchChatId,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchChatId = intent.getStringExtra("chatId")
    }
}
