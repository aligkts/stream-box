package com.alicious.streambox.platform

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.subtitles.MAX_SUBTITLE_BYTES
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.mp.KoinPlatform
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object LocalVideoAndroidBridge {
    private const val BUFFER_BYTES = 1 shl 20
    private const val RESERVE_BYTES = 64L shl 20

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val runner by lazy {
        val repository = OrphanCleaningRepository(KoinPlatform.getKoin().get())
        LocalVideoImportRunner(repository, scope, Dispatchers.IO)
    }

    /** The video the subtitle picker is open for; process-scoped so a recreated Activity still delivers the pick. */
    @Volatile var pendingSubtitleVideoId: String? = null

    /**
     * Reads a picked subtitle file (at most [MAX_SUBTITLE_BYTES] + 1 bytes, so a larger one is still recognised
     * as too large), stores it next to the video and reports the outcome. A null [uri] (cancelled) reports nothing.
     * Never logs the file name or its text.
     */
    fun attachSubtitle(context: Context, videoId: String, uri: Uri?) {
        if (uri == null) return
        val appContext = context.applicationContext
        scope.launch {
            val result = try {
                val (displayName, bytes) = withContext(Dispatchers.IO) { readSubtitle(appContext, uri) }
                if (bytes == null) {
                    SubtitleImportResult.FAILED
                } else {
                    LocalSubtitleAttacher(KoinPlatform.getKoin().get(), ioDispatcher = Dispatchers.IO)
                        .attach(videoId, displayName, bytes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SubtitleImportResult.FAILED
            }
            LocalSubtitleImport.report(SubtitleImportOutcome(videoId, result))
        }
    }

    private fun readSubtitle(context: Context, uri: Uri): Pair<String?, ByteArray?> {
        val resolver = context.contentResolver
        var displayName: String? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0 && !c.isNull(idx)) displayName = c.getString(idx)
        }
        val limit = MAX_SUBTITLE_BYTES + 1
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (buffer.size() < limit) {
                val read = input.read(chunk, 0, minOf(chunk.size, limit - buffer.size()))
                if (read < 0) break
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray()
        }
        return displayName to bytes
    }

    /** Copies picked videos into filesDir/Videos and registers them; safe to call from any Activity instance. */
    fun import(context: Context, uris: List<Uri>) {
        val appContext = context.applicationContext
        if (uris.isNotEmpty()) {
            // Leftovers of a batch the process died in. Batches run one after another under the runner's
            // mutex, so only delete when nothing is importing right now.
            if (LocalVideoImport.status.value != ImportStatus.IMPORTING) {
                localVideosDirectory(appContext).listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
            }
        }
        runner.import(uris) { uri -> copy(appContext, uri) }
    }

    private suspend fun copy(context: Context, uri: Uri): ImportedVideo? {
        val resolver = context.contentResolver
        var displayName: String? = null
        var size: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !c.isNull(nameIdx)) displayName = c.getString(nameIdx)
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
            }
        }
        val mimeExt = resolver.getType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        val fileName = localVideoFileName(UUID.randomUUID().toString(), displayName, mimeExt)

        val dir = localVideosDirectory(context)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Videos directory unavailable")
        val known = size
        if (known != null && known > dir.usableSpace - RESERVE_BYTES) return null

        val part = File(dir, "$fileName.part")
        val final = File(dir, fileName)
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open picked video")
            input.use { inp ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = inp.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (!part.renameTo(final)) throw IOException("Rename failed")
            val title = if (isPlaceholderVideoName(displayName)) {
                pickedVideoTitle(displayName, dateLabel(capturedAtMillis(context, uri)))
            } else {
                localVideoTitle(displayName)
            }
            return ImportedVideo(title, fileName, durationMillis(final), final.length())
        } catch (t: Throwable) {
            part.delete()
            final.delete()
            throw t
        }
    }

    /** DATE_TAKEN (ms), else DATE_ADDED (s), else now. Each column is optional: not every provider has it. */
    private fun capturedAtMillis(context: Context, uri: Uri): Long {
        fun column(name: String): Long? = runCatching {
            context.contentResolver.query(uri, arrayOf(name), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(name)
                if (c.moveToFirst() && idx >= 0 && !c.isNull(idx)) c.getLong(idx) else null
            }
        }.getOrNull()?.takeIf { it > 0 }
        return column(MediaStore.MediaColumns.DATE_TAKEN)
            ?: column(MediaStore.MediaColumns.DATE_ADDED)?.let { it * 1000 }
            ?: System.currentTimeMillis()
    }

    private fun dateLabel(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))

    private fun durationMillis(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(0) ?: 0
        } catch (e: Exception) {
            0
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                // Nothing to do; the duration is already known or 0.
            }
        }
    }

    /** Deletes the copied file when registering it fails, so a failed add never leaves an orphan in Videos. */
    private class OrphanCleaningRepository(
        private val delegate: LocalVideoRepository,
    ) : LocalVideoRepository by delegate {
        override suspend fun add(title: String, fileName: String, durationMillis: Long, sizeBytes: Long): LocalVideo =
            try {
                delegate.add(title, fileName, durationMillis, sizeBytes)
            } catch (t: Throwable) {
                LocalVideoFiles.delete(fileName)
                throw t
            }
    }
}
