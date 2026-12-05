package com.ttomoney.app.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PhotoStore(private val context: Context) {
    private val directory get() = File(context.filesDir, "photos").apply { mkdirs() }

    fun file(name: String): File {
        require(name.matches(Regex("[a-f0-9-]+\\.image"))) { "Invalid photo name" }
        return File(directory, name)
    }

    suspend fun import(uri: Uri): String = withContext(Dispatchers.IO) {
        val name = "${UUID.randomUUID()}.image"
        val destination = file(name)
        try {
            val resolver = context.contentResolver
            require(resolver.getType(uri)?.startsWith("image/") == true) {
                "이미지 파일을 선택해 주세요."
            }
            resolver.openInputStream(uri)?.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_PHOTO_BYTES) { "사진은 한 장당 10MB까지 첨부할 수 있어요." }
                        output.write(buffer, 0, count)
                    }
                }
            } ?: throw IOException("사진을 읽지 못했어요.")
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(destination.path, options)
            require(options.outWidth > 0 && options.outHeight > 0) { "열 수 없는 이미지예요." }
            name
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
    }

    suspend fun cleanExcept(used: Set<String>) = withContext(Dispatchers.IO) {
        directory.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    suspend fun remove(names: List<String>) = withContext(Dispatchers.IO) {
        names.forEach { file(it).delete() }
    }

    companion object {
        const val MAX_PHOTOS = 5
        const val MAX_PHOTO_BYTES = 10L * 1024 * 1024
    }
}
