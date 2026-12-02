package com.musicar.player.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options

data class AudioCoverModel(
    val audioUri: Uri,
    val albumArtUri: Uri?
)

class AudioCoverFetcher(
    private val context: Context,
    private val data: AudioCoverModel,
    private val options: Options
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val bitmap = extractEmbeddedBitmap()
            ?: loadSystemThumbnail()
            ?: loadFromAlbumArtUri()
            ?: return null

        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = false,
            dataSource = DataSource.DISK
        )
    }

    private fun extractEmbeddedBitmap(): Bitmap? {
        if (data.audioUri == Uri.EMPTY) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, data.audioUri)
            val artBytes = retriever.embeddedPicture
            if (artBytes != null && artBytes.isNotEmpty()) {
                BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun loadSystemThumbnail(): Bitmap? {
        if (data.audioUri == Uri.EMPTY) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val reqWidth = (options.size.width as? coil.size.Dimension.Pixels)?.px ?: 800
                val reqHeight = (options.size.height as? coil.size.Dimension.Pixels)?.px ?: 800
                context.contentResolver.loadThumbnail(
                    data.audioUri,
                    Size(reqWidth.coerceAtLeast(300), reqHeight.coerceAtLeast(300)),
                    null
                )
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun loadFromAlbumArtUri(): Bitmap? {
        val artUri = data.albumArtUri ?: return null
        return try {
            context.contentResolver.openInputStream(artUri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } catch (_: Exception) {
            null
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<AudioCoverModel> {
        override fun create(
            data: AudioCoverModel,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher {
            return AudioCoverFetcher(context, data, options)
        }
    }
}
