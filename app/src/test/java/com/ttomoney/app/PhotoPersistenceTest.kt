package com.ttomoney.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ttomoney.app.data.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PhotoPersistenceTest {
    class PhotoProvider : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = "image/png"
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(File(requireNotNull(context).cacheDir, requireNotNull(uri.lastPathSegment)), ParcelFileDescriptor.MODE_READ_ONLY)
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    @Test fun photoIsCopiedPrivatelyAndRetainedForUndoThenCleanedAfterDelete() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val provider = PhotoProvider().apply { attachInfo(context, ProviderInfo().apply { authority = "test.photos" }) }
        ShadowContentResolver.registerProviderInternal("test.photos", provider)
        val source = File(context.cacheDir, "receipt.png")
        source.outputStream().use { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val database = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).addCallback(LedgerDatabase.seed).build()
        val store = PhotoStore(context)
        val repository = LedgerRepository(database.ledgerDao(), store)
        try {
            repository.save(EntryInput(amount = "28000"), null, listOf(DraftPhoto(uri = Uri.parse("content://test.photos/receipt.png"))))
            val saved = database.ledgerDao().getEntries().single()
            val photo = store.file(saved.photos.single())
            source.delete()
            assertTrue(photo.isFile)
            repository.delete(saved)
            assertTrue(photo.isFile)
            repository.restore(saved)
            repository.initialize()
            assertEquals(listOf(saved), database.ledgerDao().getEntries())
            assertTrue(photo.isFile)
            repository.delete(saved)
            repository.finishDelete(saved)
            assertFalse(photo.exists())
        } finally {
            database.close()
            source.delete()
            store.cleanExcept(emptySet())
        }
    }
}
