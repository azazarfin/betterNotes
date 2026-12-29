package com.betternotes.app

import android.app.Application
import androidx.room.Room
import com.betternotes.app.data.crypto.DeviceKeyStoreManager
import com.betternotes.app.data.local.BetterNotesDatabase
import com.betternotes.app.data.local.SettingsStore
import com.betternotes.app.data.repository.VaultRepository
import com.betternotes.app.domain.io.DocumentImporter

class BetterNotesApp : Application() {
    lateinit var database: BetterNotesDatabase
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var keyStoreManager: DeviceKeyStoreManager
        private set
    lateinit var vaultRepository: VaultRepository
        private set
    lateinit var documentImporter: DocumentImporter
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            BetterNotesDatabase::class.java,
            "betternotes_encrypted.db"
        ).fallbackToDestructiveMigration(dropAllTables = false).build()

        settingsStore = SettingsStore(applicationContext)
        keyStoreManager = DeviceKeyStoreManager(applicationContext)
        vaultRepository = VaultRepository(database, settingsStore, keyStoreManager)
        documentImporter = DocumentImporter(applicationContext)
    }
}
