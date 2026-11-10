import AVFoundation
import Shared
import SwiftUI

private enum CarStyle {
    static let background = Color(red: 0.05, green: 0.05, blue: 0.06)
    static let surface = Color(red: 0.12, green: 0.13, blue: 0.15)
    static let teal = Color(red: 0, green: 0.8, blue: 0.75)
}

struct CarRootView: View {
    @ObservedObject var model: CarWindowModel
    @ObservedObject var gate: CarGate
    @ObservedObject private var mirror = MirrorReceiver.shared

    var body: some View {
        ZStack {
            CarStyle.background.ignoresSafeArea()
            if mirror.carSelected {
                CarMirrorView()
            } else {
                browserContent
            }
        }
        .foregroundColor(.white)
    }

    private var browserContent: some View {
        Group {
            if model.playerVisible {
                CarPlayerView(model: model, gate: gate)
            } else {
                VStack(spacing: 6) {
                    CarTabBar(tabs: model.visibleTabs, selection: $model.tab)
                    switch model.tab {
                    case .channels: CarChannelsView(model: model, gate: gate)
                    case .favorites: CarGrid(channels: model.favorites, empty: "Channels you favorite appear here") {
                        model.play($0, in: model.favorites, source: "favorites")
                    }
                    case .recent: CarGrid(channels: model.recents, empty: "Channels you watch appear here") {
                        model.play($0, in: model.recents, source: "recent")
                    }
                    case .videos: CarVideoGrid(videos: model.videos) { model.play($0) }
                    case .library: CarLibraryView(model: model)
                    case .cast:
                        VStack(spacing: 6) {
                            CarCastView(status: model.castStatus)
                            Button("Screen mirroring") { model.beginMirroring() }
                                .buttonStyle(.bordered)
                                .padding(.bottom, 8)
                        }
                    }
                    if let playing = model.nowPlaying, playing.state != "idle" {
                        CarMiniBar(snapshot: playing) { model.playerVisible = true }
                    }
                }
                .padding(.horizontal, 8)
                .padding(.top, 4)
            }
        }
        .foregroundColor(.white)
    }
}

/// The mirrored phone screen. Its own CALayer, separate from any phone preview, permanently
/// muted, and mounted only while the receiver's car eligibility (park gate, active scene) allows.
private struct CarMirrorView: View {
    @ObservedObject private var receiver = MirrorReceiver.shared
    @ObservedObject private var session = MirrorSession.shared
    var body: some View {
        ZStack {
            Color.black
            if receiver.carOutputAllowed && receiver.running {
                MirrorPreview(renderer: receiver.carRenderer)
            }
            VStack(spacing: 8) {
                HStack {
                    Button { session.stop() } label: {
                        Label("Back", systemImage: "chevron.left").padding(8)
                    }
                    Spacer()
                    Button("Stop") { session.stop() }.padding(8)
                }
                .font(.system(size: 14, weight: .semibold))
                .background(Color.black.opacity(0.7))
                Spacer()
                if let message = Self.message(for: session.status, outputAllowed: receiver.carOutputAllowed) {
                    Text(message)
                        .font(.system(size: 17, weight: .semibold))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 16)
                }
                Spacer()
            }
        }
        .buttonStyle(.plain)
    }

    private static func message(for status: MirrorStatus, outputAllowed: Bool) -> String? {
        if !outputAllowed { return "Video is available when parked" }
        switch status {
        case .mirroring: return nil
        case .noPicture: return "No picture yet. Protected video can't be mirrored."
        case .paused: return "Screen mirroring is paused on your iPhone."
        default: return "On your iPhone, open Cast and tap the screen mirroring button."
        }
    }
}

/// The user's own videos, with how far each was watched.
private struct CarVideoGrid: View {
    let videos: [LocalVideo]
    let onSelect: (LocalVideo) -> Void

    var body: some View {
        if videos.isEmpty {
            Spacer()
            Text("Add videos in StreamBox on your iPhone: Home › My videos")
                .foregroundColor(.gray)
                .multilineTextAlignment(.center)
            Spacer()
        } else {
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 200), spacing: 10)], spacing: 10) {
                    ForEach(videos, id: \.id) { video in
                        Button { onSelect(video) } label: { tile(video) }.buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private func tile(_ video: LocalVideo) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack {
                RoundedRectangle(cornerRadius: 10).fill(CarStyle.surface)
                Image(systemName: "film").font(.system(size: 24)).foregroundColor(CarStyle.teal)
            }
            .frame(height: 58)
            .overlay(alignment: .bottom) {
                if video.durationMillis > 0 && video.positionMillis > 0 {
                    GeometryReader { proxy in
                        Rectangle().fill(CarStyle.teal)
                            .frame(width: proxy.size.width * min(1, CGFloat(video.positionMillis) / CGFloat(video.durationMillis)), height: 3)
                            .frame(maxHeight: .infinity, alignment: .bottom)
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 10))
            Text(video.title).font(.system(size: 12, weight: .medium)).lineLimit(1)
        }
    }
}

/// What is playing, shown under the lists; tapping it returns to the player.
private struct CarMiniBar: View {
    let snapshot: CarNowPlaying
    let open: () -> Void

    private var session: PlaybackSession { CarPlayBridge.shared.session }

    var body: some View {
        HStack(spacing: 10) {
            Button(action: open) {
                HStack(spacing: 10) {
                    CarLogo(url: snapshot.logoUrl, name: snapshot.title ?? "Cast")
                        .frame(width: 40, height: 30)
                    Text(snapshot.title ?? "Cast")
                        .font(.system(size: 15, weight: .semibold))
                        .lineLimit(1)
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            Button { session.togglePlayPause() } label: {
                Image(systemName: snapshot.state == "playing" ? "pause.fill" : "play.fill")
                    .font(.system(size: 18, weight: .semibold))
                    .frame(width: 44, height: 40)
            }
            if snapshot.hasNext {
                Button { session.next() } label: {
                    Image(systemName: "forward.end.fill")
                        .font(.system(size: 18, weight: .semibold))
                        .frame(width: 44, height: 40)
                }
            }
        }
        .buttonStyle(.plain)
        .padding(.horizontal, 10)
        .padding(.vertical, 4)
        .background(CarStyle.surface)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .padding(.bottom, 4)
    }
}

private struct CarTabBar: View {
    let tabs: [CarWindowModel.Tab]
    @Binding var selection: CarWindowModel.Tab

    var body: some View {
        HStack(spacing: 6) {
            ForEach(tabs, id: \.self) { tab in
                Button { selection = tab } label: {
                    Text(tab.rawValue)
                        .font(.system(size: 13, weight: .semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                        .padding(.horizontal, 2)
                        .frame(maxWidth: .infinity, minHeight: 32, maxHeight: 32)
                        .background(selection == tab ? CarStyle.teal : CarStyle.surface)
                        .foregroundColor(selection == tab ? .black : .white)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
        }
    }
}

/// Library browsing in large rows (Jellyfin/Emby servers and Xtream movies and series): the source list (more
/// than one source), then each source's levels.
/// It never draws video: playing opens the existing player, whose picture stays behind the park gate.
private struct CarLibraryView: View {
    @ObservedObject var model: CarWindowModel

    var body: some View {
        VStack(spacing: 0) {
            if model.libraryShowsServers {
                rows {
                    ForEach(model.librarySources, id: \.id) { server in
                        let icon = server.sourceType == .xtream ? "film" : "server.rack"
                        CarLibraryRow(icon: icon, title: server.name, detail: nil, progress: nil, opens: true) {
                            model.openServer(server)
                        }
                    }
                }
            } else {
                if model.libraryCanGoBack {
                    CarLibraryRow(icon: "chevron.left", title: model.libraryTitle, detail: nil, progress: nil, opens: false) {
                        model.libraryBack()
                    }
                    .accessibilityLabel("Back")
                }
                content
            }
        }
    }

    @ViewBuilder private var content: some View {
        if let error = model.libraryError, model.libraryItems.isEmpty {
            Spacer()
            Text(error).font(.system(size: 17, weight: .semibold)).multilineTextAlignment(.center)
            Button("Retry") { model.retryLibrary() }
                .font(.system(size: 15, weight: .semibold))
                .padding(.horizontal, 20).padding(.vertical, 8)
                .frame(minHeight: 56)
                .background(CarStyle.teal).foregroundColor(.black).clipShape(Capsule())
                .buttonStyle(.plain)
                .padding(.top, 8)
            Spacer()
        } else if model.libraryItems.isEmpty {
            Spacer()
            if model.libraryLoading {
                ProgressView().progressViewStyle(.circular).tint(.white)
            } else {
                Text("Nothing here").font(.system(size: 15)).foregroundColor(.gray)
            }
            Spacer()
        } else {
            let atRoot = model.libraryPath.isEmpty
            rows {
                ForEach(Array(model.libraryItems.prefix(200)), id: \.id) { node in
                    CarLibraryRow(
                        icon: node.playable ? "play.circle.fill" : "folder.fill",
                        title: node.name,
                        detail: node.subtitle ?? (atRoot && node.playable ? "Continue watching" : nil),
                        progress: node.playable && node.durationMillis > 0 && node.positionMillis > 0
                            ? min(1, Double(node.positionMillis) / Double(node.durationMillis)) : nil,
                        opens: !node.playable
                    ) {
                        model.openLibrary(node)
                    }
                }
            }
        }
    }

    private func rows<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        ScrollView {
            LazyVStack(spacing: 6) { content() }.padding(.vertical, 4)
        }
    }
}

/// One large car row (at least 56 pt high), with an optional "S1 · E3" line and watch progress.
private struct CarLibraryRow: View {
    let icon: String
    let title: String
    let detail: String?
    let progress: Double?
    let opens: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon).font(.system(size: 20, weight: .semibold)).foregroundColor(CarStyle.teal)
                    .frame(width: 28)
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.system(size: 18, weight: .semibold)).lineLimit(1)
                    if let detail {
                        Text(detail).font(.system(size: 13)).foregroundColor(.gray).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                if opens {
                    Image(systemName: "chevron.right").font(.system(size: 15, weight: .semibold)).foregroundColor(.gray)
                }
            }
            .padding(.horizontal, 14)
            .frame(maxWidth: .infinity, minHeight: 56)
            .background(CarStyle.surface)
            .overlay(alignment: .bottom) {
                if let progress {
                    GeometryReader { proxy in
                        Rectangle().fill(CarStyle.teal)
                            .frame(width: proxy.size.width * progress, height: 3)
                            .frame(maxHeight: .infinity, alignment: .bottom)
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 10))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct CarChannelsView: View {
    @ObservedObject var model: CarWindowModel
    @ObservedObject var gate: CarGate

    var body: some View {
        if model.searchVisible {
            CarSearchView(model: model, gate: gate)
        } else {
            list
        }
    }

    private var list: some View {
        VStack(spacing: 6) {
            Button { model.searchVisible = true } label: {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").font(.system(size: 16, weight: .semibold)).foregroundColor(CarStyle.teal)
                    Text(model.searchQuery.isEmpty ? "Search" : model.searchQuery)
                        .font(.system(size: 15, weight: .semibold)).lineLimit(1)
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 12)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(CarStyle.surface)
                .clipShape(RoundedRectangle(cornerRadius: 10))
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Search")
            if model.playlists.count > 1 {
                CarChips(titles: model.playlists.map(\.name),
                         selected: model.playlists.firstIndex { $0.id == model.selectedPlaylistId } ?? 0) {
                    model.selectedPlaylistId = model.playlists[$0].id
                }
            }
            if model.categories.count > 1 {
                CarChips(titles: model.categories.map { "\($0.name) \($0.channelCount)" },
                         selected: model.selectedCategoryIndex) { model.selectedCategoryIndex = $0 }
            }
            CarGrid(channels: model.channels,
                    empty: model.playlists.isEmpty ? "Add a playlist on your iPhone" : "No channels") {
                model.play($0, in: model.channels, source: "channels")
            }
        }
    }
}

/// Search on the Channels tab: the query, large result rows (at most 50 channels) and the letter grid.
/// The grid draws, and so takes taps, only while the park gate is open; a closing gate removes it in the same
/// tick and keeps the query. Results stay readable, like the lists on other tabs.
private struct CarSearchView: View {
    @ObservedObject var model: CarWindowModel
    @ObservedObject var gate: CarGate
    /// Hides the grid so the results get the whole height; the query stays.
    @State private var keysHidden = false

    var body: some View {
        VStack(spacing: 6) {
            header
            results
            if gate.videoAllowed {
                if !keysHidden {
                    CarSearchGrid { model.press($0, videoAllowed: gate.videoAllowed) }
                }
            } else {
                Text("Search is available when parked")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(.gray)
                    .frame(maxWidth: .infinity, minHeight: 56)
                    .background(CarStyle.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
            }
        }
        .padding(.bottom, 4)
    }

    private var header: some View {
        HStack(spacing: 6) {
            Button { model.searchVisible = false } label: {
                Image(systemName: "chevron.left").font(.system(size: 20, weight: .semibold))
                    .frame(width: 56, height: 56)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Back")
            Image(systemName: "magnifyingglass").font(.system(size: 16, weight: .semibold)).foregroundColor(CarStyle.teal)
            Text(model.searchQuery.isEmpty ? "Channels and videos" : model.searchQuery)
                .font(.system(size: 20, weight: .semibold))
                .foregroundColor(model.searchQuery.isEmpty ? .gray : .white)
                .lineLimit(1)
                .truncationMode(.head)
            Spacer(minLength: 0)
            if gate.videoAllowed {
                Button(keysHidden ? "Show keys" : "Hide keys") { keysHidden.toggle() }
                    .font(.system(size: 14, weight: .semibold))
                    .padding(.horizontal, 12)
                    .frame(minHeight: 56)
                    .contentShape(Rectangle())
            }
        }
        .frame(minHeight: 56)
        .background(CarStyle.surface)
        .clipShape(RoundedRectangle(cornerRadius: 10))
        .buttonStyle(.plain)
    }

    @ViewBuilder private var results: some View {
        if model.searchChannels.isEmpty && model.searchVideos.isEmpty {
            Spacer(minLength: 0)
            Text(hint).font(.system(size: 15)).foregroundColor(.gray).multilineTextAlignment(.center)
            Spacer(minLength: 0)
        } else {
            ScrollView {
                LazyVStack(spacing: 6) {
                    ForEach(Array(model.searchChannels.prefix(50)), id: \.id) { channel in
                        CarLibraryRow(icon: "tv", title: channel.name, detail: playlistName(of: channel),
                                      progress: nil, opens: false) {
                            model.playSearchResult(channel)
                        }
                    }
                    ForEach(model.searchVideos, id: \.id) { video in
                        CarLibraryRow(
                            icon: "film",
                            title: video.title,
                            detail: "My videos",
                            progress: video.durationMillis > 0 && video.positionMillis > 0
                                ? min(1, Double(video.positionMillis) / Double(video.durationMillis)) : nil,
                            opens: false
                        ) {
                            model.play(video)
                        }
                    }
                }
                .padding(.vertical, 2)
            }
        }
    }

    private var hint: String {
        if model.searchQuery.isEmpty { return "Type a channel or video name" }
        if model.searchPending { return "Searching…" }
        // The grid types only A–Z, 0–9 and single spaces, so a word of two characters is searchable.
        if !model.searchQuery.split(separator: " ").contains(where: { $0.count >= 2 }) { return "Type at least 2 letters" }
        return "No matches"
    }

    /// The playlist name, only when there is more than one playlist to tell apart.
    private func playlistName(of channel: Channel) -> String? {
        guard model.playlists.count > 1 else { return nil }
        return model.playlists.first { $0.id == channel.playlistId }?.name
    }
}

/// Fixed 56 pt keys scroll horizontally on narrow displays rather than shrinking their tap targets.
/// Callers draw it only inside `if gate.videoAllowed`.
private struct CarSearchGrid: View {
    let onKey: (String) -> Void

    var body: some View {
        VStack(spacing: 4) {
            ForEach(Array(CarSearchKeys.shared.rows.enumerated()), id: \.offset) { _, row in
                ScrollView(.horizontal) {
                    HStack(spacing: 4) {
                        ForEach(row, id: \.self) { key in
                            Button { onKey(key) } label: {
                                label(for: key)
                                    .font(.system(size: 20, weight: .semibold))
                                    .frame(width: 56, height: 56)
                                    .background(CarStyle.surface)
                                    .clipShape(RoundedRectangle(cornerRadius: 8))
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Self.spoken(key))
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder private func label(for key: String) -> some View {
        switch key {
        case "⌫": Image(systemName: "delete.left")
        case "␣": Text("Space")
        default: Text(key)
        }
    }

    private static func spoken(_ key: String) -> String {
        switch key {
        case "⌫": return "Delete"
        case "␣": return "Space"
        default: return key
        }
    }
}

private struct CarChips: View {
    let titles: [String]
    let selected: Int
    let onSelect: (Int) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(Array(titles.enumerated()), id: \.offset) { index, title in
                    Button { onSelect(index) } label: {
                        Text(title)
                            .font(.system(size: 13, weight: .medium))
                            .lineLimit(1)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(index == selected ? CarStyle.teal.opacity(0.85) : CarStyle.surface)
                            .foregroundColor(index == selected ? .black : .white)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

private struct CarGrid: View {
    let channels: [Channel]
    let empty: String
    let onTap: (Channel) -> Void

    private let columns = [GridItem(.adaptive(minimum: 104), spacing: 8)]

    var body: some View {
        if channels.isEmpty {
            Spacer()
            Text(empty).font(.system(size: 15)).foregroundColor(.gray)
            Spacer()
        } else {
            ScrollView {
                LazyVGrid(columns: columns, spacing: 8) {
                    ForEach(channels, id: \.id) { channel in
                        Button { onTap(channel) } label: { CarTile(channel: channel) }
                            .buttonStyle(.plain)
                    }
                }
                .padding(.bottom, 8)
            }
        }
    }
}

private struct CarTile: View {
    let channel: Channel

    var body: some View {
        VStack(spacing: 4) {
            ZStack {
                RoundedRectangle(cornerRadius: 10).fill(CarStyle.surface)
                CarLogo(url: channel.logoUrl, name: channel.name)
                    .padding(8)
            }
            .frame(height: 58)
            Text(channel.name)
                .font(.system(size: 12, weight: .medium))
                .lineLimit(1)
        }
    }
}

private struct CarLogo: View {
    let url: String?
    let name: String

    var body: some View {
        let initial = Text(String(name.trimmingCharacters(in: .whitespaces).prefix(1)).uppercased())
            .font(.system(size: 22, weight: .bold))
            .foregroundColor(CarStyle.teal)
        if let url, let parsed = URL(string: url), url.lowercased().hasPrefix("http") {
            AsyncImage(url: parsed) { phase in
                if let image = phase.image {
                    image.resizable().scaledToFit()
                } else {
                    initial
                }
            }
        } else {
            initial
        }
    }
}

private struct CarCastView: View {
    let status: String

    var body: some View {
        let (title, detail): (String, String) = {
            switch status {
            case "waiting", "stopped": return ("Ready to receive", "Choose StreamBox (Car) in another app")
            case let s where s.hasPrefix("receiving"): return ("Receiving", s.hasPrefix("receiving:") ? String(s.dropFirst("receiving:".count)) : "")
            case "quotaExceeded": return ("Free casts used", "Upgrade to Pro on your iPhone")
            case "failed: no local network": return ("Cast is unavailable", "Connect to Wi-Fi or a hotspot")
            case CarCastGate.needsLocalNetwork: return ("Cast is unavailable", CarCastGate.message)
            default: return ("Cast is unavailable", "Allow Local Network access for StreamBox in Settings")
            }
        }()
        VStack(spacing: 8) {
            Spacer()
            Image(systemName: "dot.radiowaves.left.and.right").font(.system(size: 34)).foregroundColor(CarStyle.teal)
            Text(title).font(.system(size: 20, weight: .semibold))
            Text(detail).font(.system(size: 14)).foregroundColor(.gray)
            Spacer()
        }
    }
}

// MARK: Player

struct CarPlayerView: View {
    @ObservedObject var model: CarWindowModel
    @ObservedObject var gate: CarGate
    @State private var controlsVisible = true
    @State private var hideTask: DispatchWorkItem?
    @State private var subtitlePickerVisible = false

    private var snapshot: CarNowPlaying? { model.nowPlaying }
    private var session: PlaybackSession { CarPlayBridge.shared.session }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if gate.videoAllowed {
                // Both renderers, the subtitle text and the picker stay behind the same gate, so they
                // disappear in the same gate tick as the picture.
                ZStack(alignment: .bottom) {
                    if snapshot?.usingCompatibility == true, let view = CarPlayBridge.shared.currentCompatibilityView() {
                        CarCompatibilityLayer(videoView: view).id(snapshot?.renderRevision)
                    } else if let player = CarPlayBridge.shared.currentAVPlayer() {
                        CarVideoLayer(player: player).id(snapshot?.renderRevision)
                    }
                    CarSubtitleText(text: model.subtitles?.cue, raised: controlsShown, live: model.subtitles?.live == true)
                }
                if subtitlePickerVisible, let subtitles = model.subtitles {
                    CarSubtitlePicker(subtitles: subtitles) { id in
                        session.selectSubtitle(id: id)
                        subtitlePickerVisible = false
                        showControls()
                    } onClose: {
                        subtitlePickerVisible = false
                    }
                    .zIndex(1)
                }
            } else {
                // No picture unless the existing location/interface gate allows it.
                VStack(spacing: 8) {
                    Text(snapshot?.title ?? "").font(.system(size: 20, weight: .semibold))
                    Text(Self.message(for: gate.block)).font(.system(size: 14)).foregroundColor(.gray)
                        .multilineTextAlignment(.center)
                }
            }
            if snapshot?.state == "buffering" {
                ProgressView().progressViewStyle(.circular).tint(.white)
            }
            if snapshot?.state == "error" {
                VStack(spacing: 10) {
                    Text("Can't play this channel").font(.system(size: 18, weight: .semibold))
                    Button("Retry") { session.retry() }
                        .padding(.horizontal, 16).padding(.vertical, 6)
                        .background(CarStyle.teal).foregroundColor(.black).clipShape(Capsule())
                }
            }
            // The picker only draws while the gate is open, so a closing gate shows the controls in the same tick.
            if (controlsShown || !gate.videoAllowed) && !(subtitlePickerVisible && gate.videoAllowed) {
                controls
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { showControls() }
        .onAppear { showControls() }
        .onChange(of: gate.videoAllowed) { allowed in
            if !allowed { subtitlePickerVisible = false }
        }
        .onChange(of: hasSubtitleTracks) { available in
            if !available { subtitlePickerVisible = false }
        }
    }

    /// Controls show while the user touched the screen recently or the picture is not playing.
    private var controlsShown: Bool { controlsVisible || snapshot?.state != "playing" }
    private var hasSubtitleTracks: Bool { !(model.subtitles?.tracks.isEmpty ?? true) }

    private static func message(for block: VideoBlock?) -> String {
        switch block {
        case .noPermission: return "Open StreamBox on your iPhone → Car setup to allow Location"
        case .noLocation: return "Checking that the car is parked…"
        default: return "Video is available when parked"
        }
    }

    private var controls: some View {
        VStack {
            HStack {
                Button { model.playerVisible = false } label: {
                    Image(systemName: "chevron.left").font(.system(size: 20, weight: .semibold)).padding(10)
                }
                Text(snapshot?.title ?? "").font(.system(size: 16, weight: .semibold)).lineLimit(1)
                Spacer()
                if gate.videoAllowed && hasSubtitleTracks {
                    Button {
                        subtitlePickerVisible = true
                        showControls()
                    } label: {
                        Image(systemName: "captions.bubble").font(.system(size: 20, weight: .semibold))
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel("Subtitles")
                }
                if snapshot?.compatibilityAvailable == true && snapshot?.channelId != nil {
                    Button(snapshot?.usingCompatibility == true ? "Use default player" : "Try compatibility mode") {
                        if snapshot?.usingCompatibility == true { session.useNativePlayback() }
                        else { _ = session.tryCompatibilityPlayback() }
                        showControls()
                    }
                    .font(.system(size: 13, weight: .semibold))
                    .padding(8)
                    .accessibilityLabel(snapshot?.usingCompatibility == true ? "Use default player" : "Try compatibility mode")
                }
            }
            .background(LinearGradient(colors: [.black.opacity(0.7), .clear], startPoint: .top, endPoint: .bottom))
            Spacer()
            HStack(spacing: 36) {
                controlButton("backward.end.fill", enabled: snapshot?.hasPrevious == true) { session.previous() }
                controlButton(snapshot?.state == "playing" ? "pause.fill" : "play.fill", enabled: true, size: 30) {
                    session.togglePlayPause()
                }
                controlButton("forward.end.fill", enabled: snapshot?.hasNext == true) { session.next() }
            }
            .padding(.bottom, 12)
        }
        .buttonStyle(.plain)
    }

    private func controlButton(_ symbol: String, enabled: Bool, size: CGFloat = 22, action: @escaping () -> Void) -> some View {
        Button {
            action()
            showControls()
        } label: {
            Image(systemName: symbol)
                .font(.system(size: size, weight: .semibold))
                .frame(width: 56, height: 56)
                .background(Color.black.opacity(0.5))
                .clipShape(Circle())
                .opacity(enabled ? 1 : 0.35)
        }
        .disabled(!enabled)
    }

    private func showControls() {
        controlsVisible = true
        hideTask?.cancel()
        let task = DispatchWorkItem { controlsVisible = false }
        hideTask = task
        DispatchQueue.main.asyncAfter(deadline: .now() + 4, execute: task)
    }
}

/// The current line of the user's subtitle file over the car picture. Embedded tracks draw in the video itself.
private struct CarSubtitleText: View {
    let text: String?
    /// True while the player controls show, so the text sits above them.
    let raised: Bool
    let live: Bool

    var body: some View {
        if let text, !text.isEmpty {
            Group {
                if live {
                    GeometryReader { geometry in
                        let font = UIFont.systemFont(ofSize: 26, weight: .semibold)
                        let fitted = CaptionTextTail.fit(text) { candidate in
                            let bounds = (candidate as NSString).boundingRect(
                                with: CGSize(width: max(1, geometry.size.width - 20), height: .greatestFiniteMagnitude),
                                options: [.usesLineFragmentOrigin, .usesFontLeading], attributes: [.font: font], context: nil)
                            return ceil(bounds.height) <= ceil(font.lineHeight * 2)
                        }
                        Text(fitted)
                            .font(.system(size: 26, weight: .semibold))
                            .foregroundColor(.white)
                            .multilineTextAlignment(.center)
                            .lineLimit(2)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 4)
                            .background(Color.black.opacity(0.6))
                            .clipShape(RoundedRectangle(cornerRadius: 6))
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                    .frame(height: 72)
                    .padding(.horizontal, 32)
                    .padding(.bottom, raised ? 88 : 20)
                    .allowsHitTesting(false)
                } else {
                    Text(text)
                        .font(.system(size: 26, weight: .semibold))
                        .foregroundColor(.white)
                        .multilineTextAlignment(.center)
                        .lineLimit(3)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .background(Color.black.opacity(0.6))
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                        .padding(.horizontal, 32)
                        .padding(.bottom, raised ? 88 : 20)
                        .allowsHitTesting(false)
                }
            }
        }
    }
}

/// A full-screen list of large rows: Off and every offered track. Shown only while the park gate is open.
private struct CarSubtitlePicker: View {
    let subtitles: CarSubtitles
    let onSelect: (String?) -> Void
    let onClose: () -> Void

    var body: some View {
        ZStack {
            Color.black.opacity(0.75).ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture { onClose() }
            ScrollView {
                VStack(spacing: 0) {
                    row("Off", selected: subtitles.selectedId == nil) { onSelect(nil) }
                    ForEach(subtitles.tracks, id: \.id) { track in
                        row(track.label, selected: subtitles.selectedId == track.id) {
                            onSelect(track.id)
                        }
                    }
                }
                .padding(.horizontal, 32)
                .padding(.vertical, 16)
            }
        }
        .buttonStyle(.plain)
    }

    private func row(_ title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                Text(title).font(.system(size: 20, weight: .semibold)).foregroundColor(.white).lineLimit(1)
                Spacer()
                if selected {
                    Image(systemName: "checkmark").font(.system(size: 20, weight: .semibold)).foregroundColor(CarStyle.teal)
                }
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 56)
            .contentShape(Rectangle())
        }
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct CarVideoLayer: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> PlayerView {
        let view = PlayerView()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspect
        return view
    }

    func updateUIView(_ view: PlayerView, context: Context) {
        if view.playerLayer.player !== player { view.playerLayer.player = player }
    }

    static func dismantleUIView(_ view: PlayerView, coordinator: ()) {
        view.playerLayer.player = nil
    }

    final class PlayerView: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }
}

/// A container owns the libVLC drawable only while the car video gate is open.
private struct CarCompatibilityLayer: UIViewRepresentable {
    let videoView: UIView

    func makeUIView(context: Context) -> UIView {
        let container = UIView()
        container.backgroundColor = .black
        container.isUserInteractionEnabled = false
        videoView.removeFromSuperview()
        container.addSubview(videoView)
        videoView.frame = container.bounds
        videoView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        return container
    }

    func updateUIView(_ container: UIView, context: Context) {
        videoView.frame = container.bounds
    }

    static func dismantleUIView(_ container: UIView, coordinator: ()) {
        container.subviews.forEach { $0.removeFromSuperview() }
    }
}
