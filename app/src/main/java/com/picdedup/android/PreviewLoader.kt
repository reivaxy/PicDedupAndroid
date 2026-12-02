package com.picdedup.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max

class PreviewLoader(private val context: Context) {
    fun load(file: MediaFile): Bitmap {
        val uri = Uri.parse(file.id)
        return if (("." + file.name.substringAfterLast('.').folded()) in VIDEO_EXTENSIONS) video(uri) else image(uri)
    }

    private fun image(uri: Uri): Bitmap {
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val scale = max(info.size.width, info.size.height) / 1600.0
                if (scale > 1) decoder.setTargetSize((info.size.width / scale).toInt().coerceAtLeast(1),
                    (info.size.height / scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: Exception) {
            // Fallback for decoders that reject some containers; never load a full-resolution bitmap blindly.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) error("This device cannot preview this image format. Exact matching still works.")
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (max(bounds.outWidth, bounds.outHeight) / inSampleSize > 1600) inSampleSize *= 2
            }
            val bitmap = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
                ?: error("Image preview unavailable")
            val matrix = Matrix()
            context.contentResolver.openInputStream(uri)?.use {
                val exif = ExifInterface(it)
                if (exif.isFlipped) matrix.postScale(-1f, 1f)
                matrix.postRotate(exif.rotationDegrees.toFloat())
            }
            return if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
    }

    private fun video(uri: Uri): Bitmap {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
            val scale = max(width, height) / 1600.0
            val w = if (scale > 1) (width / scale).toInt() else width
            val h = if (scale > 1) (height / scale).toInt() else height
            return retriever.getScaledFrameAtTime(duration * 100, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                w.coerceAtLeast(1), h.coerceAtLeast(1)) ?: error("This device cannot preview this video codec. Exact matching still works.")
        } finally { retriever.release() }
    }
}