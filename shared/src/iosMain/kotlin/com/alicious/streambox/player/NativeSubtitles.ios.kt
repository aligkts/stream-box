package com.alicious.streambox.player

import com.alicious.streambox.subtitles.subtitleLabel
import com.alicious.streambox.subtitles.subtitleLanguageCode
import com.alicious.streambox.subtitles.uniqueLabels
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.AVFoundation.AVMediaCharacteristicContainsOnlyForcedSubtitles
import platform.AVFoundation.AVMediaCharacteristicLegible
import platform.AVFoundation.AVMediaSelectionGroup
import platform.AVFoundation.AVMediaSelectionOption
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVTextStyleRule
import platform.AVFoundation.asset
import platform.AVFoundation.currentMediaSelection
import platform.AVFoundation.loadMediaSelectionGroupForMediaCharacteristic
import platform.AVFoundation.selectMediaOption
import platform.AVFoundation.textStyleRules
import platform.CoreFoundation.CFRetain
import platform.CoreMedia.kCMTextMarkupAttribute_RelativeFontSize
import platform.Foundation.CFBridgingRelease
import platform.Foundation.languageCode
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Embedded subtitles drawn by AVPlayerLayer at 125 % of the default size (decision 7). */
@OptIn(ExperimentalForeignApi::class)
internal fun subtitleTextStyleRules(): List<AVTextStyleRule> {
    // Retain before the bridging release so the global CF constant stays balanced.
    val key = CFBridgingRelease(CFRetain(kCMTextMarkupAttribute_RelativeFontSize))
    return listOf(AVTextStyleRule(textMarkupAttributes = mapOf(key to 125)))
}

/** What the mapping needs from one `AVMediaSelectionOption`; [index] is its position in the legible group's options. */
internal data class NativeLegibleOption(
    val index: Int,
    val displayName: String?,
    val language: String?,
    val forcedOnly: Boolean,
)

/** Forced-only options are not user-selectable tracks; ids are `av:<index in group options>`. */
internal fun nativeSubtitleTracks(options: List<NativeLegibleOption>): List<SubtitleTrack> {
    val selectable = options.filterNot { it.forcedOnly }
    val labels = uniqueLabels(selectable.mapIndexed { i, o -> subtitleLabel(o.displayName, o.language, i + 1) })
    return selectable.mapIndexed { i, o -> SubtitleTrack("$AV_PREFIX${o.index}", labels[i], subtitleLanguageCode(o.language)) }
}

private const val AV_PREFIX = "av:"

/** Legible track list and selection of the current AVPlayerItem. Main thread only. */
@OptIn(ExperimentalForeignApi::class)
internal class AvLegibleSubtitles(private val currentItem: () -> AVPlayerItem?) {
    private val _tracks = MutableStateFlow<List<SubtitleTrack>>(emptyList())
    val tracks: StateFlow<List<SubtitleTrack>> = _tracks.asStateFlow()
    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    private var item: AVPlayerItem? = null
    private var loadRequested = false
    private var group: AVMediaSelectionGroup? = null
    private var options: Map<String, AVMediaSelectionOption> = emptyMap()

    /** A new item (or none): forget the previous media's tracks and apply the larger text style. */
    fun attach(newItem: AVPlayerItem?) {
        item = newItem
        loadRequested = false
        group = null
        options = emptyMap()
        _tracks.value = emptyList()
        _selectedId.value = null
        newItem?.textStyleRules = subtitleTextStyleRules()
    }

    /** Call when [readyItem] reports ReadyToPlay; loads the legible group once per item. */
    fun onReady(readyItem: AVPlayerItem) {
        if (readyItem != item) return // ObjC wrappers: compare with isEqual, never ===
        if (loadRequested) { refreshSelection(); return }
        loadRequested = true
        readyItem.asset.loadMediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicLegible) { loaded, _ ->
            dispatch_async(dispatch_get_main_queue()) { apply(readyItem, loaded) }
        }
    }

    private fun apply(loadedFor: AVPlayerItem, loaded: AVMediaSelectionGroup?) {
        if (loadedFor != item || currentItem() != loadedFor || loaded == null) return
        val all = loaded.options.mapNotNull { it as? AVMediaSelectionOption }
        val facts = all.mapIndexed { i, option ->
            NativeLegibleOption(
                index = i,
                displayName = option.displayName,
                language = option.extendedLanguageTag ?: option.locale?.languageCode,
                forcedOnly = option.hasMediaCharacteristic(AVMediaCharacteristicContainsOnlyForcedSubtitles),
            )
        }
        val tracks = nativeSubtitleTracks(facts)
        group = loaded
        options = tracks.associate { track -> track.id to all[track.id.removePrefix(AV_PREFIX).toInt()] }
        _tracks.value = tracks
        refreshSelection()
    }

    /** Publishes the option AVPlayer actually has selected (forced-only or unknown options read as Off). */
    fun refreshSelection() {
        val current = item ?: return
        val loaded = group ?: return
        val selected = current.currentMediaSelection.selectedMediaOptionInMediaSelectionGroup(loaded)
        _selectedId.value = selected?.let { option -> options.entries.firstOrNull { it.value == option }?.key }
    }

    fun select(id: String?) {
        val current = item ?: return
        val loaded = group ?: return
        val option = if (id == null) null else options[id] ?: return
        current.selectMediaOption(option, inMediaSelectionGroup = loaded)
        refreshSelection()
    }
}
