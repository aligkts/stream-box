import Foundation
import Shared

/// State for the car window, fed by the shared catalog, playback session, and cast receiver.
@MainActor
final class CarWindowModel: ObservableObject {
    enum Tab: String, CaseIterable {
        case channels = "Channels", favorites = "Favorites", recent = "Recent", videos = "Videos", library = "Library", cast = "Cast"
    }

    @Published var tab: Tab = .channels { didSet { tabChanged(from: oldValue) } }
    @Published private(set) var playlists: [Playlist] = []
    @Published var selectedPlaylistId: String? { didSet { if oldValue != selectedPlaylistId { bindCategories() } } }
    @Published private(set) var categories: [CarCategory] = []
    @Published var selectedCategoryIndex = 0 { didSet { if oldValue != selectedCategoryIndex { bindChannels() } } }
    @Published private(set) var channels: [Channel] = []
    @Published private(set) var favorites: [Channel] = []
    @Published private(set) var recents: [Channel] = []
    @Published private(set) var videos: [LocalVideo] = []
    @Published private(set) var nowPlaying: CarNowPlaying?
    /// Subtitle tracks, selection and the current line of the user's file. The text is never logged.
    @Published private(set) var subtitles: CarSubtitles?
    @Published private(set) var castStatus = "stopped"
    @Published var playerVisible = false
    /// Jellyfin/Emby sources and Xtream sources (their movies and series), by name.
    /// The Library tab shows only while this is non-empty.
    @Published private(set) var librarySources: [Playlist] = [] { didSet { librarySourcesChanged() } }
    /// The source being browsed; nil shows the source list (only when there is more than one).
    @Published private(set) var libraryServerId: String?
    /// The opened folders below the server root; empty at the root (Continue watching, then libraries).
    @Published private(set) var libraryPath: [MediaNode] = []
    @Published private(set) var libraryItems: [MediaNode] = []
    /// A fixed English text from the shared library; never a URL, token or exception.
    @Published private(set) var libraryError: String?
    @Published private(set) var libraryLoading = false
    /// The search view on the Channels tab. The query lives only here: never saved, logged or sent anywhere.
    @Published var searchVisible = false
    @Published private(set) var searchQuery = ""
    @Published private(set) var searchChannels: [Channel] = []
    @Published private(set) var searchVideos: [LocalVideo] = []
    /// A search is waiting for its answer, so an empty list is not yet "no matches".
    @Published private(set) var searchPending = false

    /// Tabs shown in the tab bar: Library only while a media server or Xtream source exists.
    var visibleTabs: [Tab] { Tab.allCases.filter { $0 != .library || !librarySources.isEmpty } }
    /// The level above the current one exists: a folder, or the server list above a server's root.
    var libraryCanGoBack: Bool { !libraryPath.isEmpty || (libraryServerId != nil && librarySources.count > 1) }
    var libraryShowsServers: Bool { libraryServerId == nil && librarySources.count > 1 }
    var libraryTitle: String {
        libraryPath.last?.name ?? librarySources.first { $0.id == libraryServerId }?.name ?? "Library"
    }

    private let catalog = CarPlayBridge.shared.catalog
    private var subscriptions: [Cancellable] = []
    private var categorySubscription: Cancellable?
    private var channelSubscription: Cancellable?
    private var castObserver: UUID?
    private var librarySubscription: Cancellable?
    private var searchSubscription: Cancellable?
    /// The items of each level above the current one, shown again at once on back while it reloads.
    private var libraryStack: [[MediaNode]] = []
    /// Playback state of the previous snapshot; nil until the first one after `start()`.
    private var lastPlaybackState: String?

    func start() {
        lastPlaybackState = nil
        subscriptions = [
            catalog.observePlaylists { [weak self] list in
                guard let self else { return }
                self.playlists = list
                if self.selectedPlaylistId == nil || !list.contains(where: { $0.id == self.selectedPlaylistId }) {
                    self.selectedPlaylistId = list.first?.id
                }
            },
            catalog.observeFavorites { [weak self] in self?.favorites = $0 },
            catalog.observeRecents { [weak self] in self?.recents = $0 },
            catalog.observeLocalVideos { [weak self] in self?.videos = $0 },
            catalog.observeLibrarySources { [weak self] in self?.librarySources = $0 },
            CarPlayBridge.shared.playback.observe { [weak self] snapshot in
                guard let self else { return }
                // Ordinary playback owns the car: starting it (idle → non-idle) stops mirroring
                // to the car; later snapshots of the same playback do not.
                let previousState = self.lastPlaybackState
                self.lastPlaybackState = snapshot.state
                if MirrorStatus.ordinaryPlaybackTookCar(previous: previousState, current: snapshot.state) {
                    MirrorSession.shared.ordinaryPlaybackStarted()
                }
                let castStarted = snapshot.isExternal && self.nowPlaying?.isExternal != true
                self.nowPlaying = snapshot
                // A cast from another app opens the player on its own.
                if castStarted { self.playerVisible = true }
                if snapshot.state == "idle" { self.playerVisible = false }
            },
            CarPlayBridge.shared.playback.observeSubtitles { [weak self] in self?.subtitles = $0 },
        ]
        castObserver = DlnaReceiver.shared.addObserver { [weak self] in self?.castStatus = $0 }
    }

    func stop() {
        (subscriptions + [categorySubscription, channelSubscription, librarySubscription, searchSubscription].compactMap { $0 })
            .forEach { $0.cancel() }
        subscriptions = []
        searchSubscription = nil
        searchPending = false
        categorySubscription = nil
        channelSubscription = nil
        librarySubscription = nil
        libraryLoading = false
        subtitles = nil
        if let castObserver { DlnaReceiver.shared.removeObserver(castObserver) }
        castObserver = nil
        DlnaReceiver.shared.stop(for: .carTab)
    }

    func play(_ channel: Channel, in list: [Channel], source: String) {
        CarPlayBridge.shared.playFromCar(
            channelId: channel.id,
            queue: list.map(\.id),
            source: source,
            videoSupported: false
        )
        playerVisible = true
    }

    func play(_ video: LocalVideo) {
        CarPlayBridge.shared.playLocalVideoFromCar(videoId: video.id)
        playerVisible = true
    }

    /// Recheck the current gate on every key press, including a tap queued before the grid disappeared.
    func press(_ key: String, videoAllowed: Bool) {
        let next = CarSearchKt.applyParkedKey(query: searchQuery, key: key, videoAllowed: videoAllowed)
        guard next != searchQuery else { return }
        searchQuery = next
        searchSubscription?.cancel()
        searchPending = true
        searchSubscription = CarPlayBridge.shared.search.search(query: next) { [weak self] channels, videos in
            guard let self else { return }
            self.searchChannels = Array(channels.prefix(50))
            self.searchVideos = videos
            self.searchPending = false
        }
    }

    /// A search result: its queue is the shown channel results from the same playlist, in result order.
    func playSearchResult(_ channel: Channel) {
        play(channel, in: searchChannels.filter { $0.playlistId == channel.playlistId }, source: "search")
    }

    /// Opens one source from the source list.
    func openServer(_ server: Playlist) {
        guard libraryServerId != server.id else { return }
        libraryServerId = server.id
        libraryPath = []
        libraryStack = []
        loadLibrary(keeping: [])
    }

    /// Opens a folder, library, series or season; a playable item plays instead.
    func openLibrary(_ node: MediaNode) {
        if node.playable { play(node); return }
        // A double tap must not push the same level twice.
        guard libraryServerId != nil, libraryPath.last?.id != node.id else { return }
        libraryStack.append(libraryItems)
        libraryPath.append(node)
        loadLibrary(keeping: [])
    }

    /// Up one level: the parent folder, then the source root, then the source list (more than one source).
    func libraryBack() {
        if !libraryPath.isEmpty {
            libraryPath.removeLast()
            loadLibrary(keeping: libraryStack.popLast() ?? [])
        } else if librarySources.count > 1 {
            librarySubscription?.cancel()
            librarySubscription = nil
            libraryServerId = nil
            libraryItems = []
            libraryError = nil
            libraryLoading = false
        }
    }

    func retryLibrary() {
        loadLibrary(keeping: libraryItems)
    }

    /// Plays a server item through the same player as the user's own videos; its picture stays behind the gate.
    func play(_ node: MediaNode) {
        guard node.playable, let serverId = libraryServerId else { return }
        // The player opens only once the item was started or the playing item is adopted; a later tap wins.
        _ = CarPlayBridge.shared.library.play(playlistId: serverId, items: libraryItems, node: node) { [weak self] in
            self?.playerVisible = true
        }
    }

    /// The car's "Screen mirroring" entry: takes the car for mirroring (stopping any playback)
    /// and waits for the broadcast started from the phone's Cast tab.
    func beginMirroring() {
        MirrorSession.shared.prepareForCar()
        tab = .channels
        playerVisible = false
    }

    private func tabChanged(from old: Tab) {
        guard old != tab else { return }
        if tab == .cast {
            if CarCastGate.mayStartReceiver { DlnaReceiver.shared.start(for: .carTab) } else { castStatus = CarCastGate.needsLocalNetwork }
        } else if old == .cast {
            DlnaReceiver.shared.stop(for: .carTab)
        }
        // Back on the tab: show the level again with current progress (for example after playback).
        if tab == .library, libraryServerId != nil { loadLibrary(keeping: libraryItems) }
    }

    private func librarySourcesChanged() {
        if let id = libraryServerId, !librarySources.contains(where: { $0.id == id }) {
            librarySubscription?.cancel()
            librarySubscription = nil
            libraryServerId = nil
            libraryPath = []
            libraryStack = []
            libraryItems = []
            libraryError = nil
            libraryLoading = false
        }
        if libraryServerId == nil, librarySources.count == 1, let only = librarySources.first {
            libraryServerId = only.id
            if tab == .library { loadLibrary(keeping: []) }
        }
        if librarySources.isEmpty, tab == .library { tab = .channels }
    }

    /// Loads the current level. [kept] stays on screen while it loads, and also when a reload of it fails.
    private func loadLibrary(keeping kept: [MediaNode]) {
        librarySubscription?.cancel()
        libraryItems = kept
        libraryError = nil
        guard let serverId = libraryServerId else {
            libraryLoading = false
            return
        }
        libraryLoading = true
        librarySubscription = CarPlayBridge.shared.library.load(playlistId: serverId, parent: libraryPath.last) { [weak self] result in
            guard let self else { return }
            self.libraryLoading = false
            if let error = result.error, !kept.isEmpty, error != CarLibrary.companion.SIGN_IN_AGAIN,
               error != CarLibrary.companion.ACCOUNT_REJECTED {
                // A failed quiet reload keeps the list that is already shown; an account problem is shown.
                return
            }
            self.libraryItems = Array(result.items.prefix(200))
            self.libraryError = result.error
        }
    }

    private func bindCategories() {
        categorySubscription?.cancel()
        channelSubscription?.cancel()
        categories = []
        channels = []
        guard let playlistId = selectedPlaylistId else { return }
        categorySubscription = catalog.observeCategories(playlistId: playlistId, otherLabel: "Other") { [weak self] list in
            guard let self else { return }
            self.categories = list
            if self.selectedCategoryIndex >= list.count { self.selectedCategoryIndex = 0 }
            self.bindChannels()
        }
    }

    private func bindChannels() {
        channelSubscription?.cancel()
        guard let playlistId = selectedPlaylistId else { return }
        let categoryId = categories.indices.contains(selectedCategoryIndex) ? categories[selectedCategoryIndex].id : nil
        channelSubscription = catalog.observeChannels(playlistId: playlistId, categoryId: categoryId) { [weak self] in
            self?.channels = $0
        }
    }
}
