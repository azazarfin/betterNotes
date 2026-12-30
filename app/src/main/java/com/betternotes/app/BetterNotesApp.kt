package com.betternotes.app

import android.app.Application
import androidx.room.Room
import com.betternotes.app.data.crypto.DeviceKeyStoreManager
import com.betternotes.app.data.local.BetterNotesDatabase
import com.betternotes.app.data.local.SettingsStore
import com.betternotes.app.data.repository.VaultRepository
import com.betternotes.app.domain.io.DocumentImporter
import com.betternotes.app.domain.io.WebImageDownloader

class BetterNotesApp : Application() {
    lateinit var database: BetterNotesDatabase
        private set
    lateinit var keyStoreManager: DeviceKeyStoreManager
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var vaultRepository: VaultRepository
        private set

    // Lazily initialized so cold app startup stays fast and skips PDFBox/OkHttp setup until needed
    val documentImporter: DocumentImporter by lazy { DocumentImporter(applicationContext) }
    val webImageDownloader: WebImageDownloader by lazy { WebImageDownloader(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            BetterNotesDatabase::class.java,
            "betternotes_encrypted.db"
        )
            .addMigrations(BetterNotesDatabase.MIGRATION_1_2)
            .fallbackToDestructiveMigration(dropAllTables = false)
            .build()

        keyStoreManager = DeviceKeyStoreManager(applicationContext)
        settingsStore = SettingsStore(applicationContext, keyStoreManager)
        vaultRepository = VaultRepository(applicationContext, database, settingsStore, keyStoreManager)
    }
}
