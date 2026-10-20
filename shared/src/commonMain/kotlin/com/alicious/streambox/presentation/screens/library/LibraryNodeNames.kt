package com.alicious.streambox.presentation.screens.library

import androidx.compose.runtime.Composable
import com.alicious.streambox.domain.library.XtreamLibrarySource
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.library_movies
import com.alicious.streambox.resources.library_season_n
import com.alicious.streambox.resources.library_series
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** A node name the app writes itself, so it follows the app language; [number] fills "Season %1$d". */
internal data class NodeName(val res: StringResource, val number: Int? = null)

/**
 * The phone text for the names the Xtream source makes up: its two libraries (by id) and its seasons (by the
 * `season:` id and number). Server-given names (Jellyfin/Emby, Xtream categories and titles) are null: shown as is.
 * The domain keeps English names as the car window's fallback; the ids never change.
 */
internal fun nodeName(node: MediaNode): NodeName? = when {
    node.kind == MediaNodeKind.LIBRARY && node.id == XtreamLibrarySource.MOVIES_ID -> NodeName(Res.string.library_movies)
    node.kind == MediaNodeKind.LIBRARY && node.id == XtreamLibrarySource.SERIES_ID -> NodeName(Res.string.library_series)
    node.kind == MediaNodeKind.SEASON && node.id.startsWith(XtreamLibrarySource.SEASON) ->
        node.seasonNumber?.let { NodeName(Res.string.library_season_n, it) }
    else -> null
}

@Composable
internal fun displayName(node: MediaNode): String {
    val name = nodeName(node) ?: return node.name
    return if (name.number != null) stringResource(name.res, name.number) else stringResource(name.res)
}
