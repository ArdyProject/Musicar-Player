package com.musicar.player.lyrics

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

object LrcRepository {

    private val TIME_TAG_PATTERN = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]")
    private val OFFSET_TAG_PATTERN = Pattern.compile("\\[offset:([+-]?\\d+)\\]", Pattern.CASE_INSENSITIVE)

    suspend fun findLyricsForTrack(
        context: Context,
        title: String,
        artist: String,
        filePath: String?,
        contentUri: Uri?
    ): LyricsResult? = withContext(Dispatchers.IO) {
        // 1. Direct file scan in same folder and Lyrics subfolders
        if (!filePath.isNullOrBlank()) {
            val audioFile = File(filePath)
            val parentDir = audioFile.parentFile
            val baseName = audioFile.nameWithoutExtension

            val candidateFiles = buildList {
                if (parentDir != null) {
                    add(File(parentDir, "$baseName.lrc"))
                    add(File(parentDir, "$baseName.LRC"))
                    add(File(parentDir, "$title.lrc"))
                    if (artist.isNotBlank() && artist != "Unknown Artist") {
                        add(File(parentDir, "$artist - $title.lrc"))
                        add(File(parentDir, "$title - $artist.lrc"))
                    }
                    add(File(parentDir, "Lyrics/$baseName.lrc"))
                    add(File(parentDir, "lyrics/$baseName.lrc"))
                    parentDir.parentFile?.let { grandParent ->
                        add(File(grandParent, "Lyrics/$baseName.lrc"))
                    }
                }
                val extDir = Environment.getExternalStorageDirectory()
                add(File(extDir, "Lyrics/$baseName.lrc"))
                add(File(extDir, "Lyrics/$title.lrc"))
                add(File(extDir, "Music/Lyrics/$baseName.lrc"))
            }

            for (file in candidateFiles) {
                if (file.exists() && file.isFile && file.canRead()) {
                    val raw = readTextSmart(file.readBytes())
                    val parsed = parseLrcContent(raw, file.name)
                    if (parsed != null) return@withContext parsed
                }
            }
        }

        // 2. MediaStore.Files query for .lrc files (works reliably across Scoped Storage on Android 11+)
        val mediaStoreResult = queryMediaStoreForLrc(context, title, artist, filePath)
        if (mediaStoreResult != null) return@withContext mediaStoreResult

        // 3. Fallback: Embedded ID3v2 USLT lyrics inside the MP3/audio file
        if (!filePath.isNullOrBlank()) {
            val embedded = extractEmbeddedId3Lyrics(File(filePath))
            if (!embedded.isNullOrBlank()) {
                val parsed = parseLrcContent(embedded, "Embedded Lyrics")
                if (parsed != null) return@withContext parsed
            }
        }

        if (contentUri != null) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, contentUri)
                // Custom metadata key fallback if supported
                val metaText = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_WRITER)
                if (!metaText.isNullOrBlank() && metaText.contains("[0")) {
                    val parsed = parseLrcContent(metaText, "Metadata Lyrics")
                    if (parsed != null) return@withContext parsed
                }
            } catch (_: Exception) {
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }

        null
    }

    suspend fun loadLyricsFromUri(context: Context, uri: Uri): LyricsResult? = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext null
            val raw = readTextSmart(bytes)
            parseLrcContent(raw, uri.lastPathSegment ?: "Custom .lrc")
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun queryMediaStoreForLrc(
        context: Context,
        title: String,
        artist: String,
        filePath: String?
    ): LyricsResult? {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val baseFileName = if (!filePath.isNullOrBlank()) File(filePath).nameWithoutExtension else ""
        val targetNames = buildSet {
            if (baseFileName.isNotBlank()) add("${baseFileName.lowercase()}.lrc")
            if (title.isNotBlank()) add("${title.lowercase()}.lrc")
            if (artist.isNotBlank() && artist != "Unknown Artist" && title.isNotBlank()) {
                add("${artist.lowercase()} - ${title.lowercase()}.lrc")
                add("${title.lowercase()} - ${artist.lowercase()}.lrc")
            }
        }
        if (targetNames.isEmpty()) return null

        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME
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

                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameCol) ?: continue
                    if (targetNames.contains(displayName.lowercase())) {
                        val id = cursor.getLong(idCol)
                        val lrcUri = ContentUris.withAppendedId(collection, id)
                        val bytes = context.contentResolver.openInputStream(lrcUri)?.use { it.readBytes() }
                        if (bytes != null) {
                            val parsed = parseLrcContent(readTextSmart(bytes), displayName)
                            if (parsed != null) return parsed
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    fun parseLrcContent(rawContent: String, sourceLabel: String): LyricsResult? {
        if (rawContent.isBlank()) return null

        var offsetMs = 0L
        val offsetMatcher = OFFSET_TAG_PATTERN.matcher(rawContent)
        if (offsetMatcher.find()) {
            offsetMs = offsetMatcher.group(1)?.toLongOrNull() ?: 0L
        }

        val syncedLines = mutableListOf<LrcLine>()
        val plainLines = mutableListOf<LrcLine>()

        rawContent.lines().forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEachIndexed

            val matcher = TIME_TAG_PATTERN.matcher(line)
            val timestamps = mutableListOf<Long>()
            var lastMatchEnd = 0

            while (matcher.find()) {
                val mins = matcher.group(1)?.toLongOrNull() ?: 0L
                val secs = matcher.group(2)?.toLongOrNull() ?: 0L
                val fracStr = matcher.group(3)
                val millis = when (fracStr?.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                val totalMs = (mins * 60_000L + secs * 1000L + millis + offsetMs).coerceAtLeast(0L)
                timestamps.add(totalMs)
                lastMatchEnd = matcher.end()
            }

            if (timestamps.isNotEmpty()) {
                val lyricText = line.substring(lastMatchEnd).trim()
                if (lyricText.isNotEmpty()) {
                    for (ts in timestamps) {
                        syncedLines.add(LrcLine(ts, lyricText))
                    }
                }
            } else if (!line.startsWith("[")) {
                plainLines.add(LrcLine(index * 4000L, line))
            }
        }

        return when {
            syncedLines.isNotEmpty() -> {
                syncedLines.sortBy { it.timeMs }
                LyricsResult(syncedLines, isSynced = true, sourceLabel = sourceLabel)
            }
            plainLines.isNotEmpty() -> {
                LyricsResult(plainLines, isSynced = false, sourceLabel = sourceLabel)
            }
            else -> null
        }
    }

    private fun readTextSmart(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        return try {
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            String(bytes, Charset.forName("ISO-8859-1"))
        }
    }

    private fun extractEmbeddedId3Lyrics(file: File): String? {
        if (!file.exists() || !file.canRead() || file.length() < 128) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(10)
                raf.readFully(header)
                if (header[0] != 'I'.code.toByte() ||
                    header[1] != 'D'.code.toByte() ||
                    header[2] != '3'.code.toByte()
                ) return null

                val majorVersion = header[3].toInt() and 0xFF
                val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
                    ((header[7].toInt() and 0x7F) shl 14) or
                    ((header[8].toInt() and 0x7F) shl 7) or
                    (header[9].toInt() and 0x7F)

                val limit = tagSize.coerceAtMost(512 * 1024)
                val tagData = ByteArray(limit)
                raf.readFully(tagData)

                var pos = 0
                while (pos + 10 < tagData.size) {
                    val frameId = String(tagData, pos, 4, StandardCharsets.ISO_8859_1)
                    if (frameId[0] == ' ') break

                    val frameSize = if (majorVersion >= 4) {
                        ((tagData[pos + 4].toInt() and 0x7F) shl 21) or
                            ((tagData[pos + 5].toInt() and 0x7F) shl 14) or
                            ((tagData[pos + 6].toInt() and 0x7F) shl 7) or
                            (tagData[pos + 7].toInt() and 0x7F)
                    } else {
                        ((tagData[pos + 4].toInt() and 0xFF) shl 24) or
                            ((tagData[pos + 5].toInt() and 0xFF) shl 16) or
                            ((tagData[pos + 6].toInt() and 0xFF) shl 8) or
                            (tagData[pos + 7].toInt() and 0xFF)
                    }

                    if (frameSize <= 0 || pos + 10 + frameSize > tagData.size) break

                    if (frameId == "USLT" && frameSize > 4) {
                        val encoding = tagData[pos + 10].toInt() and 0xFF
                        val charset = when (encoding) {
                            1 -> StandardCharsets.UTF_16
                            2 -> StandardCharsets.UTF_16BE
                            3 -> StandardCharsets.UTF_8
                            else -> StandardCharsets.ISO_8859_1
                        }
                        // Skip 1 byte encoding + 3 bytes language + descriptor
                        var textStart = pos + 14
                        while (textStart < pos + 10 + frameSize && tagData[textStart] != 0.toByte()) {
                            textStart++
                        }
                        if (textStart < pos + 10 + frameSize) textStart++
                        if (encoding == 1 || encoding == 2) {
                            while (textStart < pos + 10 + frameSize && tagData[textStart] == 0.toByte()) {
                                textStart++
                            }
                        }
                        val len = (pos + 10 + frameSize) - textStart
                        if (len > 0) {
                            return String(tagData, textStart, len, charset)
                        }
                    }
                    pos += 10 + frameSize
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
