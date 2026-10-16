package com.alicious.streambox.platform

import com.alicious.streambox.carplay.CarPlayBridge
import com.alicious.streambox.domain.repository.LocalVideoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/** Called by the Swift importer once it has copied a picked video into app storage. */
object LocalVideoBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun importStarted() = LocalVideoImport.report(ImportStatus.IMPORTING)

    /** All picked videos are handled (or the picker was dismissed). */
    fun importFinished(anyFailed: Boolean) =
        LocalVideoImport.report(if (anyFailed) ImportStatus.FAILED else ImportStatus.IDLE)

    fun imported(title: String, fileName: String, durationMillis: Long, sizeBytes: Long) {
        CarPlayBridge.ensureStarted()
        scope.launch {
            KoinPlatform.getKoin().get<LocalVideoRepository>().add(title, fileName, durationMillis, sizeBytes)
        }
    }
}
