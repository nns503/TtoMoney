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
import com.ttomoney.app.data.ledgerMigration2To3
import com.ttomoney.app.data.ledgerMigration3To4
import com.ttomoney.app.data.merchantKey
import com.ttomoney.app.imports.AutomaticImportSettings
import com.ttomoney.app.imports.NotificationSource
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

private val Context.preferences by preferencesDataStore(name = "settings")

class TtoMoneyApplication : Application() {
    val database by lazy {
        Room.databaseBuilder(this, LedgerDatabase::class.java, "ledger.db")
            .addMigrations(ledgerMigration1To2, ledgerMigration2To3, ledgerMigration3To4).addCallback(LedgerDatabase.seed).build()
    }
    val repository by lazy { LedgerRepository(database.ledgerDao(), PhotoStore(this)) }
    val paymentImporter by lazy { PaymentImporter(database) }
    private val darkKey = booleanPreferencesKey("dark_mode")
    private val importKey = booleanPreferencesKey("import_enabled")
    private val disclosureKey = booleanPreferencesKey("notification_access_disclosed")
    private val sourcesKey = stringSetPreferencesKey("import_sources")
    private val exclusionsKey = stringSetPreferencesKey("import_excluded_keywords")
    private val merchantExclusionsKey = stringSetPreferencesKey("import_excluded_merchants")
    private val settings get() = preferences.data.catch {
        if (it is IOException) emit(emptyPreferences()) else throw it
    }
    val darkMode get() = settings.map { it[darkKey] ?: false }
    val automaticImportSettings get() = settings.map {
        val enabled = it[importKey] ?: false
        AutomaticImportSettings(
            enabled = enabled,
            disclosureAccepted = it[disclosureKey] == true,
            selectedPackages = it[sourcesKey] ?: legacySources(enabled),
            excludedKeywords = it[exclusionsKey].orEmpty(),
            excludedMerchants = it[merchantExclusionsKey].orEmpty(),
        )
    }
    private val importFailure = MutableStateFlow(false)
    val failedImport = importFailure.asStateFlow()

    fun reportImportFailure() { importFailure.value = true }

    suspend fun acceptImportDisclosure() {
        preferences.edit { it[disclosureKey] = true }
    }

    suspend fun setImportEnabled(enabled: Boolean) {
        preferences.edit {
            // Preserve a pre-existing SOL Pay opt-in, including after toggling off and on.
            if (it[sourcesKey] == null) it[sourcesKey] = legacySources(it[importKey] == true)
            it[importKey] = enabled
        }
    }

    suspend fun setNotificationSource(packageName: String, enabled: Boolean) {
        require(NotificationSource.find(packageName) != null)
        preferences.edit {
            val previous = it[sourcesKey] ?: legacySources(it[importKey] == true)
            it[sourcesKey] = if (enabled) previous + packageName else previous - packageName
        }
    }

    suspend fun setExcludedKeyword(keyword: String, enabled: Boolean) {
        val clean = keyword.trim().take(40)
        if (clean.isEmpty()) return
        preferences.edit {
            val previous = it[exclusionsKey].orEmpty()
            val remaining = previous.filterNot { value -> value.equals(clean, ignoreCase = true) }.toSet()
            it[exclusionsKey] = if (enabled) remaining + clean else remaining
        }
    }

    suspend fun setExcludedMerchant(merchant: String, enabled: Boolean) {
        val key = merchantKey(merchant)
        if (key.isBlank()) return
        preferences.edit {
            val previous = it[merchantExclusionsKey].orEmpty().filterNot { value -> merchantKey(value) == key }.toSet()
            it[merchantExclusionsKey] = if (enabled) previous + merchant.trim() else previous
        }
    }

    private fun legacySources(enabled: Boolean) = if (enabled) setOf(NotificationSource.SOL_PAY.packageName) else emptySet()

    suspend fun setDarkMode(enabled: Boolean) {
        preferences.edit { it[darkKey] = enabled }
    }
}
