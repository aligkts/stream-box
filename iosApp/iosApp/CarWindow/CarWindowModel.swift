import Foundation
import Shared

/// State for the car window, fed by the shared catalog, playback session, and cast receiver.
@MainActor
final class CarWindowModel: ObservableObject {
    enum Tab: String, CaseIterable { case channels = "Channels", favorites = "Favorites", recent = "Recent", videos = "Videos", cast = "Cast" }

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

    private let catalog = CarPlayBridge.shared.catalog
    private var subscriptions: [Cancellable] = []
    private var categorySubscription: Cancellable?
    private var channelSubscription: Cancellable?
    private var castObserver: UUID?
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
        (subscriptions + [categorySubscription, channelSubscription].compactMap { $0 }).forEach { $0.cancel() }
        subscriptions = []
        categorySubscription = nil
        channelSubscription = nil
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

    /// The car's "Screen mirroring" entry: takes the car for mirroring (stopping any playback)
    /// and waits for the broadcast started from the phone's Cast tab.
    func beginMirroring() {
        MirrorSession.shared.prepareForCar()
        tab = .channels
        playerVisible = false
    }

    private func tabChanged(from old: Tab) {
        guard old != tab else { return }
        if tab == .cast { DlnaReceiver.shared.start(for: .carTab) } else if old == .cast { DlnaReceiver.shared.stop(for: .carTab) }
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
