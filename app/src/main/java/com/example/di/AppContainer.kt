package com.example.di

import android.content.Context
import com.example.R
import com.example.crypto.E2eeProtocol
import com.example.crypto.KeyStoreVault
import com.example.crypto.MediaCryptoManager
import com.example.data.local.ChatWaveDatabase
import com.example.data.local.PreferencesManager
import com.example.data.repository.AdminBackupManager
import com.example.data.repository.ChatWaveRepository
import com.example.payments.PayPalPaymentProvider
import com.example.payments.PaymentProvider
import com.google.firebase.firestore.FirebaseFirestore

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val vault = KeyStoreVault(appContext)
    val protocol = E2eeProtocol(vault)
    val mediaCrypto = MediaCryptoManager(appContext)
    val preferences = PreferencesManager(appContext)
    val localDb = ChatWaveDatabase.getInstance(appContext, vault)

    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
    }

    val paymentProvider: PaymentProvider = PayPalPaymentProvider()

    val repository: ChatWaveRepository by lazy {
        ChatWaveRepository(
            appContext = appContext,
            db = firestore,
            localDb = localDb,
            vault = vault,
            protocol = protocol,
            mediaCrypto = mediaCrypto,
            prefs = preferences,
        )
    }

    val adminBackupManager: AdminBackupManager by lazy {
        AdminBackupManager(
            appContext = appContext,
            db = firestore,
            localDb = localDb,
            vault = vault,
            protocol = protocol,
            paymentProvider = paymentProvider,
        )
    }
}
