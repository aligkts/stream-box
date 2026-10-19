package com.alicious.streambox.player

import com.alicious.streambox.subtitles.subtitleLabel
import com.alicious.streambox.subtitles.subtitleLanguageCode
import com.alicious.streambox.subtitles.uniqueLabels

/** One Media3 text track as read from `Tracks.groups[groupIndex]`, track [trackIndex]. Pure data so the mapping is testable in commonTest. */
internal data class ExoTextTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String?,
    val language: String?,
    val supported: Boolean,
    val selected: Boolean,
)

internal data class ExoSubtitleList(val tracks: List<SubtitleTrack>, val selectedId: String?)

private const val EXO_PREFIX = "exo:"

/** Supported text tracks become `exo:<group>:<track>` with readable unique labels; the selection is the first selected one. */
internal fun exoSubtitleTracks(infos: List<ExoTextTrackInfo>): ExoSubtitleList {
    val supported = infos.filter { it.supported }
    val labels = uniqueLabels(supported.mapIndexed { i, t -> subtitleLabel(t.label, t.language, i + 1) })
    val tracks = supported.mapIndexed { i, t ->
        SubtitleTrack("$EXO_PREFIX${t.groupIndex}:${t.trackIndex}", labels[i], subtitleLanguageCode(t.language))
    }
    val selected = supported.indexOfFirst { it.selected }
    return ExoSubtitleList(tracks, if (selected >= 0) tracks[selected].id else null)
}

/** `exo:<group>:<track>` → (group, track); anything else is null. */
internal fun parseExoSubtitleId(id: String): Pair<Int, Int>? {
    if (!id.startsWith(EXO_PREFIX)) return null
    val parts = id.removePrefix(EXO_PREFIX).split(':')
    if (parts.size != 2) return null
    val group = parts[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    val track = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    return group to track
}
