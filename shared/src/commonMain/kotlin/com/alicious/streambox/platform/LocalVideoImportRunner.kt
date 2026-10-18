package com.alicious.streambox.platform

import com.alicious.streambox.domain.repository.LocalVideoRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

data class ImportedVideo(val title: String, val fileName: String, val durationMillis: Long, val sizeBytes: Long)

private val extensionRule = Regex("^[A-Za-z0-9]{1,5}$")

private fun extensionOf(name: String?): String? {
    val ext = name?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() } ?: return null
    return ext.takeIf { extensionRule.matches(it) }
}

/** Title shown in My videos: display name without a 1-5 char alphanumeric extension; blank gives "Video". */
fun localVideoTitle(displayName: String?): String {
    val name = displayName?.trim().orEmpty()
    val stripped = if (extensionOf(name) != null) name.substringBeforeLast('.') else name
    return stripped.trim().ifEmpty { "Video" }
}

/** "<id>.<ext>": ext from displayName if 1-5 alphanumerics, else mimeExtension (same rule), else "mp4"; lowercased; never contains '/'. */
fun localVideoFileName(id: String, displayName: String?, mimeExtension: String?): String {
    val ext = (extensionOf(displayName) ?: mimeExtension?.takeIf { extensionRule.matches(it) } ?: "mp4").lowercase()
    return "${id.replace('/', '_')}.$ext"
}

class LocalVideoImportRunner(
    private val repository: LocalVideoRepository,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val report: (ImportStatus) -> Unit = LocalVideoImport::report,
) {
    private val mutex = Mutex()
    private var active = 0
    private var anyFailed = false

    /** Copies items one at a time on [ioDispatcher]; null or a thrown exception (not CancellationException) counts as a failure. */
    fun <T> import(items: List<T>, copy: suspend (T) -> ImportedVideo?) {
        if (items.isEmpty()) {
            if (active == 0) report(ImportStatus.IDLE)
            return
        }
        active++
        report(ImportStatus.IMPORTING)
        scope.launch {
            try {
                mutex.withLock {
                    for (item in items) {
                        val video = try {
                            withContext(ioDispatcher) { copy(item) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                        if (video == null) {
                            anyFailed = true
                            continue
                        }
                        try {
                            repository.add(video.title, video.fileName, video.durationMillis, video.sizeBytes)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            anyFailed = true
                        }
                    }
                }
            } finally {
                active--
                if (active == 0) {
                    val failed = anyFailed
                    anyFailed = false
                    report(if (failed) ImportStatus.FAILED else ImportStatus.IDLE)
                }
            }
        }
    }
}

/**
 * True when a picked file has no real name: blank, or only digits once the extension is dropped
 * (the Android Photo Picker reports the media id, such as "20", as the display name).
 */
fun isPlaceholderVideoName(displayName: String?): Boolean {
    val name = displayName?.trim().orEmpty()
    val stripped = (if (extensionOf(name) != null) name.substringBeforeLast('.') else name).trim()
    return stripped.all { it in '0'..'9' }
}

/** [localVideoTitle], except a placeholder name becomes "Video <dateLabel>" (dateLabel is yyyy-MM-dd HH:mm). */
fun pickedVideoTitle(displayName: String?, dateLabel: String): String =
    if (isPlaceholderVideoName(displayName)) "Video $dateLabel" else localVideoTitle(displayName)
