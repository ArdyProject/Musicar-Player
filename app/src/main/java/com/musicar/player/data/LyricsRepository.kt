package com.musicar.player.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object LyricsRepository {

    data class LrcEntry(
        val normalizedBaseName: String,
        val filePath: String,
        val uri: Uri?
    )

    private var indexedLrcEntries: List<LrcEntry> = emptyList()

    suspend fun indexLrcFiles(context: Context) = withContext(Dispatchers.IO) {
        val entries = mutableListOf<LrcEntry>()
        val seenPaths = mutableSetOf<String>()

        // 1. Scan via MediaStore.Files for all .lrc files on device
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA
        )
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%.lrc")

        try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: continue
                    val path = cursor.getString(dataCol) ?: ""
                    val uri = ContentUris.withAppendedId(collection, id)
                    val baseName = displayName.substringBeforeLast('.').normalizeKey()

                    if (path.isNotBlank()) seenPaths.add(path)
                    entries.add(
                        LrcEntry(
                            normalizedBaseName = baseName,
                            filePath = path,
                            uri = uri
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }

        // 2. Also scan common Lyrics directories directly
        val commonDirs = listOf(
            File(Environment.getExternalStorageDirectory(), "Lyrics"),
            File(Environment.getExternalStorageDirectory(), "Music/Lyrics"),
            File(Environment.getExternalStorageDirectory(), "Download")
        )
        for (dir in commonDirs) {
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.extension.equals("lrc", ignoreCase = true)) {
                        if (seenPaths.add(file.absolutePath)) {
                            entries.add(
                                LrcEntry(
                                    normalizedBaseName = file.nameWithoutExtension.normalizeKey(),
                                    filePath = file.absolutePath,
                                    uri = Uri.fromFile(file)
                                )
                            )
                        }
                    }
                }
            }
        }

        indexedLrcEntries = entries
    }

    fun matchLrcForAudio(audioFilePath: String, title: String, artist: String): LrcEntry? {
        if (audioFilePath.isNotBlank()) {
            val audioFile = File(audioFilePath)
            val parentDir = audioFile.parentFile
            val baseName = audioFile.nameWithoutExtension

            // Direct sibling .lrc file (e.g. /Music/Song.mp3 -> /Music/Song.lrc)
            if (parentDir != null && parentDir.exists()) {
                val directLrc = File(parentDir, "$baseName.lrc")
                if (directLrc.exists() && directLrc.isFile) {
                    return LrcEntry(
                        normalizedBaseName = baseName.normalizeKey(),
                        filePath = directLrc.absolutePath,
                        uri = Uri.fromFile(directLrc)
                    )
                }
                val subDirLrc = File(File(parentDir, "Lyrics"), "$baseName.lrc")
                if (subDirLrc.exists() && subDirLrc.isFile) {
                    return LrcEntry(
                        normalizedBaseName = baseName.normalizeKey(),
                        filePath = subDirLrc.absolutePath,
                        uri = Uri.fromFile(subDirLrc)
                    )
                }
            }

            // Match against indexed MediaStore .lrc entries by filename
            val normFileBase = baseName.normalizeKey()
            indexedLrcEntries.firstOrNull { it.normalizedBaseName == normFileBase }?.let {
                return it
            }
        }

        // Match by "Artist - Title" or "Title"
        val normTitle = title.normalizeKey()
        val normArtistTitle = "$artist - $title".normalizeKey()

        return indexedLrcEntries.firstOrNull {
            it.normalizedBaseName == normArtistTitle || it.normalizedBaseName == normTitle
        }
    }

    suspend fun loadLyrics(
        context: Context,
        audioFilePath: String,
        title: String,
        artist: String,
        explicitLrcPath: String?,
        explicitLrcUri: Uri?
    ): List<LyricLine> = withContext(Dispatchers.IO) {
        val rawText = readRawLyrics(context, explicitLrcPath, explicitLrcUri)
            ?: matchLrcForAudio(audioFilePath, title, artist)?.let { matched ->
                readRawLyrics(context, matched.filePath, matched.uri)
            }
            ?: return@withContext emptyList()

        LrcParser.parse(rawText)
    }

    suspend fun loadLyricsFromUri(context: Context, uri: Uri): List<LyricLine> = withContext(Dispatchers.IO) {
        val text = try {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        } catch (_: Exception) {
            null
        } ?: return@withContext emptyList()

        LrcParser.parse(text)
    }

    private fun readRawLyrics(context: Context, path: String?, uri: Uri?): String? {
        if (!path.isNullOrBlank()) {
            try {
                val file = File(path)
                if (file.exists() && file.canRead()) {
                    return file.readText(Charsets.UTF_8)
                }
            } catch (_: Exception) {
            }
        }
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    return it.readText()
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun String.normalizeKey(): String {
        return this.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
