package com.alicious.streambox.platform

import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.subtitles.MAX_SUBTITLE_BYTES
import com.alicious.streambox.subtitles.decodeSubtitleBytes
import com.alicious.streambox.subtitles.parseSubtitles
import com.alicious.streambox.util.randomId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

enum class SubtitleImportResult { ADDED, UNSUPPORTED, TOO_LARGE, EMPTY, FAILED }

data class SubtitleImportOutcome(val videoId: String, val result: SubtitleImportResult)

/**
 * Lets the phone player open the system file picker. The platform app assigns [pick]; the copy into app storage
 * happens through [LocalSubtitleAttacher] and the result comes back through [report].
 */
object LocalSubtitleImport {
    var pick: ((videoId: String) -> Unit)? = null

    private val _outcomes = MutableSharedFlow<SubtitleImportOutcome>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val outcomes: SharedFlow<SubtitleImportOutcome> = _outcomes.asSharedFlow()

    fun report(outcome: SubtitleImportOutcome) {
        _outcomes.tryEmit(outcome)
    }
}

/** "<id>.srt" or "<id>.vtt" for a picked file name, or null for any other extension. The user's name is never used on disk. */
fun localSubtitleFileName(id: String, displayName: String?): String? {
    val extension = displayName?.substringAfterLast('.', "")?.lowercase() ?: return null
    if (extension != "srt" && extension != "vtt") return null
    return "${id.replace('/', '_')}.$extension"
}

/** Decoding, parsing and file work run on [ioDispatcher], so callers may use it from the main thread. */
class LocalSubtitleAttacher(
    private val repository: LocalVideoRepository,
    private val write: (String, String) -> Boolean = LocalVideoFiles::writeSubtitle,
    private val delete: (String) -> Unit = LocalVideoFiles::delete,
    private val newId: () -> String = ::randomId,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend fun attach(videoId: String, displayName: String?, bytes: ByteArray): SubtitleImportResult =
        withContext(ioDispatcher) { attachHere(videoId, displayName, bytes) }

    private suspend fun attachHere(videoId: String, displayName: String?, bytes: ByteArray): SubtitleImportResult {
        val video = try {
            repository.get(videoId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return SubtitleImportResult.FAILED
        val fileName = localSubtitleFileName(newId(), displayName) ?: return SubtitleImportResult.UNSUPPORTED
        if (bytes.size > MAX_SUBTITLE_BYTES) return SubtitleImportResult.TOO_LARGE
        val text = decodeSubtitleBytes(bytes)
        // Stored as UTF-8: a near-limit cp1254 file can grow past the limit and would then never be readable.
        if (text.encodeToByteArray().size > MAX_SUBTITLE_BYTES) return SubtitleImportResult.TOO_LARGE
        if (parseSubtitles(text).size == 0) return SubtitleImportResult.EMPTY
        if (!write(fileName, text)) return SubtitleImportResult.FAILED
        try {
            repository.setSubtitleFile(videoId, fileName)
        } catch (e: CancellationException) {
            delete(fileName)
            throw e
        } catch (_: Exception) {
            delete(fileName)
            return SubtitleImportResult.FAILED
        }
        // The video may have been deleted while the file was written; then nothing references the new file.
        // If the re-read itself fails, keep the file: the column was just set and may point at it.
        val stillThere = try {
            repository.get(videoId) != null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            true
        }
        if (!stillThere) {
            delete(fileName)
            return SubtitleImportResult.FAILED
        }
        video.subtitleFileName?.takeIf { it != fileName }?.let(delete)
        return SubtitleImportResult.ADDED
    }

    suspend fun remove(videoId: String): Unit = withContext(ioDispatcher) {
        val old = repository.get(videoId)?.subtitleFileName ?: return@withContext
        repository.setSubtitleFile(videoId, null)
        delete(old)
    }
}
