import CarPlay
import Shared
import UIKit

/// Builds the car's tab bar and lists from the shared catalog and keeps them up to date.
@available(iOS 26.4, *)
final class CarPlayBrowser: NSObject, CPTabBarTemplateDelegate, CPInterfaceControllerDelegate {
    private let interfaceController: CPInterfaceController
    /// Whether this car can show video. Items marked for video are dead on a car that cannot,
    /// so the presentation of every item is chosen from this.
    private let videoSupported: Bool
    private let catalog = CarPlayBridge.shared.catalog
    private let logos = LogoLoader(targetSize: CPListItem.maximumImageSize)

    private let channelsTemplate = CPListTemplate(title: carString("tab.channels"), sections: [])
    private let favoritesTemplate = CPListTemplate(title: carString("tab.favorites"), sections: [])
    private let recentTemplate = CPListTemplate(title: carString("tab.recent"), sections: [])
    private let castTemplate = CPListTemplate(title: carString("tab.cast"), sections: [])
    private var rootTemplates: [CPListTemplate] = []

    private var rootSubscriptions: [Cancellable] = []
    private var channelsRootSubscriptions: [Cancellable] = []
    private var pushedSubscriptions: [Cancellable] = []
    private var pushedPlaylistId: String?
    private var castObserver: UUID?
    /// The Recent tab shows the user's own videos above recently watched channels.
    private var recentChannels: [Channel] = []
    private var localVideos: [LocalVideo] = []

    init(interfaceController: CPInterfaceController, videoSupported: Bool) {
        self.interfaceController = interfaceController
        self.videoSupported = videoSupported
        super.init()
    }

    func start() {
        configureTab(channelsTemplate, symbol: "tv", emptyTitle: "empty.playlists.title", emptySubtitle: "empty.playlists.subtitle")
        configureTab(favoritesTemplate, symbol: "star", emptyTitle: "empty.favorites.title", emptySubtitle: "empty.favorites.subtitle")
        configureTab(recentTemplate, symbol: "clock", emptyTitle: "empty.recent.title", emptySubtitle: "empty.recent.subtitle")
        configureTab(castTemplate, symbol: "dot.radiowaves.left.and.right", emptyTitle: nil, emptySubtitle: nil)

        rootTemplates = Array([channelsTemplate, favoritesTemplate, recentTemplate, castTemplate]
            .prefix(CPTabBarTemplate.maximumTabCount))
        let tabBar = CPTabBarTemplate(templates: rootTemplates)
        tabBar.delegate = self
        interfaceController.delegate = self
        interfaceController.setRootTemplate(tabBar, animated: false, completion: nil)

        rootSubscriptions = [
            catalog.observePlaylists { [weak self] playlists in self?.playlistsChanged(playlists) },
            catalog.observeFavorites { [weak self] channels in
                self?.show(channels, in: self?.favoritesTemplate, source: "favorites")
            },
            catalog.observeRecents { [weak self] channels in
                self?.recentChannels = channels
                self?.renderRecent()
            },
            catalog.observeLocalVideos { [weak self] videos in
                self?.localVideos = videos
                self?.renderRecent()
            },
        ]
        renderCast(status: "stopped")
        castObserver = DlnaReceiver.shared.addObserver { [weak self] status in self?.renderCast(status: status) }

        #if DEBUG
        // TEMPORARY for in-car cast testing: open on the Cast tab. Revert this block when testing ends.
        if rootTemplates.contains(where: { $0 === castTemplate }) {
            tabBar.select(castTemplate)
            DlnaReceiver.shared.start(for: .carTab)
        }
        #endif
    }

    func stop() {
        (rootSubscriptions + channelsRootSubscriptions + pushedSubscriptions).forEach { $0.cancel() }
        rootSubscriptions = []
        channelsRootSubscriptions = []
        pushedSubscriptions = []
        if let castObserver { DlnaReceiver.shared.removeObserver(castObserver) }
        castObserver = nil
        DlnaReceiver.shared.stop(for: .carTab)
    }

    // MARK: Tabs

    private func configureTab(_ template: CPListTemplate, symbol: String, emptyTitle: String?, emptySubtitle: String?) {
        template.tabImage = UIImage(systemName: symbol)
        if let emptyTitle { template.emptyViewTitleVariants = [carString(emptyTitle)] }
        if let emptySubtitle { template.emptyViewSubtitleVariants = [carString(emptySubtitle)] }
    }

    func tabBarTemplate(_ tabBarTemplate: CPTabBarTemplate, didSelect selectedTemplate: CPTemplate) {
        // The receiver is only on the network while the Cast tab is the one on screen.
        if selectedTemplate === castTemplate {
            DlnaReceiver.shared.start(for: .carTab)
        } else {
            DlnaReceiver.shared.stop(for: .carTab)
        }
    }

    func templateDidAppear(_ aTemplate: CPTemplate, animated: Bool) {
        // Back at a root tab: everything that was pushed is gone, so drop its subscriptions.
        guard aTemplate is CPTabBarTemplate || rootTemplates.contains(where: { $0 === aTemplate }) else { return }
        pushedSubscriptions.forEach { $0.cancel() }
        pushedSubscriptions = []
        pushedPlaylistId = nil
    }

    // MARK: Channels tab

    private func playlistsChanged(_ playlists: [Playlist]) {
        channelsRootSubscriptions.forEach { $0.cancel() }
        channelsRootSubscriptions = []

        if let pushed = pushedPlaylistId, !playlists.contains(where: { $0.id == pushed }) {
            // The playlist being browsed was deleted on the phone.
            interfaceController.popToRootTemplate(animated: true, completion: nil)
        }

        if playlists.count == 1, let only = playlists.first {
            channelsRootSubscriptions = bind(playlistId: only.id, to: channelsTemplate)
            return
        }
        let items = playlists.map { playlist -> CPListItem in
            let item = CPListItem(text: playlist.name, detailText: Self.channelCountText(Int(playlist.channelCount)))
            item.accessoryType = .disclosureIndicator
            item.handler = { [weak self] _, completion in
                self?.push(playlist: playlist)
                completion()
            }
            return item
        }
        channelsTemplate.updateSections(items.isEmpty ? [] : [CPListSection(items: items)])
    }

    private func push(playlist: Playlist) {
        let template = CPListTemplate(title: playlist.name, sections: [])
        template.emptyViewTitleVariants = [carString("empty.channels.title")]
        pushedPlaylistId = playlist.id
        pushedSubscriptions += bind(playlistId: playlist.id, to: template)
        interfaceController.pushTemplate(template, animated: true, completion: nil)
    }

    /// Shows a playlist's categories in `template`, or its channels directly when there is at most one group.
    private func bind(playlistId: String, to template: CPListTemplate) -> [Cancellable] {
        var channelSubscription: Cancellable?
        let categories = catalog.observeCategories(playlistId: playlistId, otherLabel: carString("category.other")) {
            [weak self, weak template] categories in
            guard let self, let template else { return }
            channelSubscription?.cancel()
            channelSubscription = nil
            if categories.count <= 1 {
                channelSubscription = self.catalog.observeChannels(
                    playlistId: playlistId,
                    categoryId: categories.first?.id
                ) { [weak self, weak template] channels in
                    self?.show(channels, in: template, source: "channels")
                }
                return
            }
            let items = categories.map { category -> CPListItem in
                let item = CPListItem(text: category.name, detailText: Self.channelCountText(Int(category.channelCount)))
                item.accessoryType = .disclosureIndicator
                item.handler = { [weak self] _, completion in
                    self?.push(category: category, playlistId: playlistId)
                    completion()
                }
                return item
            }
            template.updateSections([CPListSection(items: items)])
        }
        return [categories, BlockCancellable { channelSubscription?.cancel() }]
    }

    private func push(category: CarCategory, playlistId: String) {
        let template = CPListTemplate(title: category.name, sections: [])
        template.emptyViewTitleVariants = [carString("empty.channels.title")]
        pushedPlaylistId = playlistId
        pushedSubscriptions.append(
            catalog.observeChannels(playlistId: playlistId, categoryId: category.id) { [weak self, weak template] channels in
                self?.show(channels, in: template, source: "channels")
            }
        )
        interfaceController.pushTemplate(template, animated: true, completion: nil)
    }

    private static func channelCountText(_ count: Int) -> String {
        count == 1 ? carString("category.count.one") : carString("category.count", count)
    }

    // MARK: Channel lists

    private func show(_ channels: [Channel], in template: CPListTemplate?, source: String) {
        guard let template else { return }
        let limit = CPListTemplate.maximumItemCount
        let shown = Array(channels.prefix(limit))
        let queue = shown.map(\.id)
        let items = shown.map { channel -> CPListItem in
            let item = CPListItem(text: channel.name, detailText: nil, image: LogoLoader.placeholder)
            item.playbackConfiguration = CPPlaybackConfiguration(
                preferredPresentation: videoSupported ? .video : .audio,
                playbackAction: .play,
                elapsedTime: .zero,
                duration: .zero
            )
            item.handler = { [weak self] _, completion in
                self?.play(channel, queue: queue, source: source)
                completion()
            }
            logos.image(for: channel.logoUrl) { [weak item] image in
                if let image { item?.setImage(image) }
            }
            return item
        }
        guard !items.isEmpty else {
            template.updateSections([])
            return
        }
        let header = channels.count > shown.count
            ? carString("list.truncated", shown.count, channels.count)
            : nil
        template.updateSections([CPListSection(items: items, header: header, sectionIndexTitle: nil)])
    }

    /// Recent tab: "My videos" (if any) above the recently watched channels. The tab bar has no room
    /// for a fifth tab on most cars, so own videos live here in the template UI.
    private func renderRecent() {
        show(recentChannels, in: recentTemplate, source: "recent")
        guard !localVideos.isEmpty else { return }
        let videoItems = localVideos.prefix(CPListTemplate.maximumItemCount).map { video -> CPListItem in
            let item = CPListItem(text: video.title, detailText: nil, image: UIImage(systemName: "film"))
            item.playbackConfiguration = CPPlaybackConfiguration(
                preferredPresentation: videoSupported ? .video : .audio,
                playbackAction: .play,
                elapsedTime: .zero,
                duration: .zero
            )
            item.handler = { [weak self] _, completion in
                self?.play(video)
                completion()
            }
            return item
        }
        let videos = CPListSection(items: Array(videoItems), header: carString("section.videos"), sectionIndexTitle: nil)
        let channels = recentTemplate.sections.map {
            CPListSection(items: $0.items, header: carString("section.recent"), sectionIndexTitle: nil)
        }
        recentTemplate.updateSections([videos] + channels)
    }

    private func play(_ video: LocalVideo) {
        CarPlayBridge.shared.playLocalVideoFromCar(videoId: video.id)
        if !videoSupported, interfaceController.topTemplate !== CPNowPlayingTemplate.shared {
            interfaceController.pushTemplate(CPNowPlayingTemplate.shared, animated: true, completion: nil)
        }
    }

    private func play(_ channel: Channel, queue: [String], source: String) {
        CarPlayBridge.shared.playFromCar(
            channelId: channel.id,
            queue: queue,
            source: source,
            videoSupported: videoSupported
        )
        // With video the system presents the picture itself; without it, show Now Playing.
        if !videoSupported, interfaceController.topTemplate !== CPNowPlayingTemplate.shared {
            interfaceController.pushTemplate(CPNowPlayingTemplate.shared, animated: true, completion: nil)
        }
    }

    // MARK: Cast tab

    private func renderCast(status: String) {
        let title: String
        var detail: String?
        switch status {
        case "waiting":
            title = carString("cast.waiting.title")
            detail = carString("cast.waiting.subtitle")
        case let receiving where receiving.hasPrefix("receiving"):
            title = carString("cast.receiving.title")
            detail = receiving.hasPrefix("receiving:") ? String(receiving.dropFirst("receiving:".count)) : nil
        case "quotaExceeded":
            title = carString("cast.quota.title")
            detail = carString("cast.quota.subtitle")
        case "stopped":
            title = carString("cast.starting.title")
            detail = carString("cast.waiting.subtitle")
        case "failed: no local network":
            title = carString("cast.failed.title")
            detail = carString("cast.failed.network")
        default:
            title = carString("cast.failed.title")
            detail = carString("cast.failed.generic")
        }
        #if DEBUG
        // TEMPORARY for in-car cast testing: show where the receiver listens.
        if let base = DlnaReceiver.shared.baseURL {
            detail = [detail, base].compactMap { $0 }.joined(separator: "  ")
        }
        #endif
        let item = CPListItem(
            text: title,
            detailText: detail,
            image: UIImage(systemName: "dot.radiowaves.left.and.right")
        )
        // Status only. A list item that never completes its handler shows a spinner forever.
        item.handler = { _, completion in completion() }
        castTemplate.updateSections([CPListSection(items: [item])])
    }
}

/// Lets a closure stand in where the shared code's `Cancellable` is expected.
final class BlockCancellable: NSObject, Cancellable {
    private let block: () -> Void
    init(_ block: @escaping () -> Void) { self.block = block }
    func cancel() { block() }
}
