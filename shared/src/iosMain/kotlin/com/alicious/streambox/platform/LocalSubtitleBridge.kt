package com.alicious.streambox.platform

import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.subtitles.MAX_SUBTITLE_BYTES
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.mp.KoinPlatform
import platform.Foundation.NSData
import platform.posix.memcpy

/** Called by the Swift importer with the bytes of a subtitle file the user picked for a video. Never logs names or text. */
object LocalSubtitleBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Swift reads at most this many bytes, so a larger file is still recognised as too large. */
    val readLimitBytes: Long = MAX_SUBTITLE_BYTES.toLong() + 1

    fun attach(videoId: String, displayName: String?, data: NSData) {
        scope.launch {
            val result = try {
                val bytes = withContext(Dispatchers.Default) { data.toByteArray() }
                // The attacher decodes, parses and writes on its own background dispatcher.
                LocalSubtitleAttacher(KoinPlatform.getKoin().get<LocalVideoRepository>()).attach(videoId, displayName, bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SubtitleImportResult.FAILED
            }
            LocalSubtitleImport.report(SubtitleImportOutcome(videoId, result))
        }
    }

    /** The picked file could not be read. */
    fun failed(videoId: String) {
        scope.launch { LocalSubtitleImport.report(SubtitleImportOutcome(videoId, SubtitleImportResult.FAILED)) }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        val bytes = ByteArray(size)
        if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
        return bytes
    }
}
