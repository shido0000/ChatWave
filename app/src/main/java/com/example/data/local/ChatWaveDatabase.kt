package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.crypto.KeyStoreVault
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        UserEntity::class,
        ChatEntity::class,
        MessageEntity::class,
        SessionEntity::class,
        SenderKeyEntity::class,
        ReadReceiptEntity::class,
        ReactionEntity::class,
        SafetyNumberEntity::class,
        ReportEntity::class,
        EntitlementEntity::class,
        OutboxOpEntity::class,
        AppMetaEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class ChatWaveDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao
    abstract fun cryptoStateDao(): CryptoStateDao
    abstract fun interactionDao(): InteractionDao
    abstract fun entitlementDao(): EntitlementDao
    abstract fun outboxDao(): OutboxDao
    abstract fun appMetaDao(): AppMetaDao

    companion object {
        const val SCHEMA_VERSION = 2

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Schema v2 adds encrypted attachment filename and local deletion flags without losing user data
                db.execSQL("ALTER TABLE messages ADD COLUMN fileName TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN deletedForMe INTEGER NOT NULL DEFAULT 0")
                db.execSQL("INSERT OR REPLACE INTO app_meta (`key`, `value`) VALUES ('schema_version', '2')")
            }
        }

        @Volatile
        private var instance: ChatWaveDatabase? = null

        fun getInstance(context: Context, vault: KeyStoreVault): ChatWaveDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext, vault).also { instance = it }
            }
        }

        private fun buildDatabase(context: Context, vault: KeyStoreVault): ChatWaveDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = vault.getOrCreateDbPassphrase()
            val factory = SupportOpenHelperFactory(passphrase)
            return Room.databaseBuilder(context, ChatWaveDatabase::class.java, "chatwave_e2ee.db")
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
