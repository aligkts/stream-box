package com.alicious.streambox.player

/**
 * One subtitle track. [id] is engine-specific (`av:<i>`, `vlc:<id>`, `exo:<group>:<track>`) or
 * [EXTERNAL_SUBTITLE_ID]; a selection is a track id, and null means Off.
 */
data class SubtitleTrack(
    val id: String,
    val label: String,
    val language: String? = null,
    val isExternal: Boolean = false,
)

const val EXTERNAL_SUBTITLE_ID = "external"

/** What the user chose for the current media. Engine ids change across engines, so embedded choices carry label and language. */
sealed interface SubtitleIntent {
    data object Off : SubtitleIntent
    data object External : SubtitleIntent
    data class Embedded(val label: String, val language: String?) : SubtitleIntent
}

/** The embedded track an engine should select; [id] null turns embedded subtitles off. */
data class EmbeddedSelection(val id: String?)

/**
 * What to ask the engine for so that it follows [intent], given what it reports. Null means "leave the engine
 * alone": no intent, already matching, or tracks not known yet. Label is matched before language.
 */
fun reconcileSubtitle(intent: SubtitleIntent?, tracks: List<SubtitleTrack>, selectedId: String?): EmbeddedSelection? =
    when (intent) {
        null -> null
        SubtitleIntent.Off, SubtitleIntent.External -> if (selectedId != null) EmbeddedSelection(null) else null
        is SubtitleIntent.Embedded -> {
            if (tracks.isEmpty()) {
                null
            } else {
                val target = tracks.firstOrNull { it.label.equals(intent.label, ignoreCase = true) }
                    ?: intent.language?.let { language -> tracks.firstOrNull { it.language == language } }
                if (target?.id == selectedId) null else EmbeddedSelection(target?.id)
            }
        }
    }
