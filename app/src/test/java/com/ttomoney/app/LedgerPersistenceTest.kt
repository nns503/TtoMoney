package com.ttomoney.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ttomoney.app.data.*
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LedgerPersistenceTest {
    private lateinit var context: Context
    private lateinit var database: LedgerDatabase
    private val name = "ledger-persistence-test.db"

    private fun open() = Room.databaseBuilder(context, LedgerDatabase::class.java, name).addCallback(LedgerDatabase.seed).build()

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(name)
        database = open()
    }

    @After fun tearDown() {
        database.close()
        context.deleteDatabase(name)
    }

    @Test fun recordSurvivesDatabaseReopenWithMemoAndPhotoNames() = runBlocking {
        val entry = LedgerEntry(kind = EntryKind.EXPENSE, amount = 12000, date = LocalDate.of(2026, 11, 2), category = "식비", title = "점심", memo = "친구와 식사", photos = listOf("12345678-1234-1234-1234-123456789abc.image"))
        database.ledgerDao().save(entry)
        database.close()
        database = open()
        assertEquals(listOf(entry), database.ledgerDao().getEntries())
    }

    @Test fun editPreservesIdentityAndDeleteCanBeRestored() = runBlocking {
        val dao = database.ledgerDao()
        val entry = LedgerEntry(kind = EntryKind.INCOME, amount = 100000, date = LocalDate.of(2026, 11, 2))
        dao.save(entry)
        val edited = entry.copy(amount = 120000, title = "수정한 수입")
        dao.save(edited)
        assertEquals(listOf(edited), dao.getEntries())
        dao.delete(entry.id)
        assertTrue(dao.getEntries().isEmpty())
        dao.restore(edited)
        dao.restore(edited)
        assertEquals(listOf(edited), dao.getEntries())
    }

    @Test fun invalidDraftDoesNotChangeStoredData() = runBlocking {
        val repository = LedgerRepository(database.ledgerDao(), PhotoStore(context))
        val entry = LedgerEntry(kind = EntryKind.EXPENSE, amount = 1000, date = LocalDate.of(2026, 11, 2))
        database.ledgerDao().save(entry)
        try {
            repository.save(EntryInput(amount = "0"), entry, emptyList())
            fail("Invalid amount should fail before writing")
        } catch (_: IllegalArgumentException) { }
        assertEquals(listOf(entry), database.ledgerDao().getEntries())
    }

    @Test fun bulkDeleteRemovesOnlyMatchingRowsAndTheirNotes() = runBlocking {
        val dao = database.ledgerDao()
        val day = LocalDate.of(2026, 11, 2)
        val first = LedgerEntry(kind = EntryKind.EXPENSE, amount = 12000, date = day, memo = "삭제")
        val second = first.copy(id = "another", amount = 2500)
        val preserved = first.copy(id = "preserved", date = day.plusDays(1), memo = "유지")
        listOf(first, second, preserved).forEach { dao.save(it) }
        val note = requireNotNull(database.ledgerStorage().findEntry(first.id)?.contentId)
        assertEquals(setOf(first.id, second.id), dao.deleteEntries(setOf(first.id, second.id, "missing")).map { it.id }.toSet())
        assertNull(database.ledgerStorage().findContent(note))
        assertEquals(listOf(preserved), dao.getEntries())
    }

    @Test fun unreadablePhotoDoesNotOverwriteOriginalRecord() = runBlocking {
        val repository = LedgerRepository(database.ledgerDao(), PhotoStore(context))
        val original = LedgerEntry(kind = EntryKind.EXPENSE, amount = 28000, date = LocalDate.of(2026, 11, 2), memo = "기존 메모")
        database.ledgerDao().save(original)
        try {
            repository.save(EntryInput(amount = "30000", memo = "새 메모"), original,
                listOf(DraftPhoto(uri = android.net.Uri.parse("content://missing-provider/photo"))))
            fail("Unreadable photo must fail before committing")
        } catch (_: Exception) { }
        assertEquals(listOf(original), database.ledgerDao().getEntries())
    }
}
