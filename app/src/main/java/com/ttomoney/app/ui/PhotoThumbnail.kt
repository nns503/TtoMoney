package com.ttomoney.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ttomoney.app.data.DraftPhoto
import com.ttomoney.app.data.PhotoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PhotoThumbnail(
    photo: DraftPhoto,
    store: PhotoStore,
    modifier: Modifier = Modifier,
    description: String = "첨부 사진",
    onClick: (() -> Unit)? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, photo) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                fun stream() = photo.storedName?.let { store.file(it).inputStream() }
                    ?: context.contentResolver.openInputStream(requireNotNull(photo.uri))
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                stream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
                // A new Options instance starts with inSampleSize = 0.
                val options = BitmapFactory.Options().apply { inSampleSize = 1 }
                while (bounds.outWidth / options.inSampleSize > 800 || bounds.outHeight / options.inSampleSize > 800) {
                    options.inSampleSize *= 2
                }
                stream()?.use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(
        modifier = modifier.size(88.dp).background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(it, description, Modifier.matchParentSize(), contentScale = contentScale)
        } ?: Text("사진", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
