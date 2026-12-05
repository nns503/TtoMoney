package com.ttomoney.app

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.ttomoney.app.data.LedgerDatabase
import com.ttomoney.app.data.LedgerRepository
import com.ttomoney.app.data.PhotoStore
import com.ttomoney.app.data.PaymentImporter
import com.ttomoney.app.data.ledgerMigration1To2
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

private val Context.preferences by preferencesDataStore(name = "settings")

class TtoMoneyApplication : Application() {
    val database by lazy {
        Room.databaseBuilder(this, LedgerDatabase::class.java, "ledger.db")
            .addMigrations(ledgerMigration1To2).build()
    }
    val repository by lazy { LedgerRepository(database.ledgerDao(), PhotoStore(this)) }
    val paymentImporter by lazy { PaymentImporter(database) }
    private val darkKey = booleanPreferencesKey("dark_mode")
    private val importKey = booleanPreferencesKey("import_enabled")
    private val exclusionsKey = stringSetPreferencesKey("import_excluded_keywords")
    private val settings get() = preferences.data.catch {
        if (it is IOException) emit(emptyPreferences()) else throw it
    }
    val darkMode get() = settings.map { it[darkKey] ?: false }
    val importEnabled get() = settings.map { it[importKey] ?: false }
    val excludedKeywords get() = settings.map { it[exclusionsKey].orEmpty() }
    private val importFailure = MutableStateFlow(false)
    val failedImport = importFailure.asStateFlow()

    fun reportImportFailure() { importFailure.value = true }

    suspend fun setImportEnabled(enabled: Boolean) {
        preferences.edit { it[importKey] = enabled }
    }

    suspend fun setExcludedKeyword(keyword: String, enabled: Boolean) {
        val clean = keyword.trim().take(40)
        if (clean.isEmpty()) return
        preferences.edit {
            val previous = it[exclusionsKey].orEmpty()
            it[exclusionsKey] = if (enabled) previous + clean else previous - clean
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        preferences.edit { it[darkKey] = enabled }
    }
}
