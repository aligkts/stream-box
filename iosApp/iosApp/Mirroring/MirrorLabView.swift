#if DEBUG
import AVKit
import Combine
import ReplayKit
import Shared
import SwiftUI
import UIKit

struct MirrorLabView: View {
    @ObservedObject private var receiver = MirrorReceiver.shared
    @StateObject private var floating = MirrorFloatingPreview()
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.dismiss) private var dismiss
    @State private var carConnected = CarPlayBridge.shared.session.carConnected
    private let connectionCheck = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        NavigationView {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(carConnected ? "Car screen experiment" : "Phone screen experiment").font(.headline)
                    Text("Prepare the preview, then use Apple's broadcast button. Switch to a nonprotected app and return here to inspect reception. Protected video may be blank.")
                        .font(.subheadline).foregroundColor(.secondary)
                    if carConnected {
                        Text(receiver.carSelected ? "The car preview uses its video gate. Start and stop the broadcast here." : "Choose Screen mirroring in the car Cast screen before preparing a car preview.")
                            .foregroundColor(.orange)
                    }
                    Text(receiver.status).accessibilityIdentifier("mirrorStatus")
                    MirrorPreview(renderer: receiver.renderer)
                        .frame(height: 230)
                        .background(Color.black)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    HStack {
                        Text("Video: \(receiver.videoFrames)")
                        Spacer()
                        Text("Audio: \(receiver.audioPackets)")
                    }.font(.caption.monospacedDigit())
                    Text("Dropped packets: \(receiver.droppedPackets)").font(.caption)
                    Text(receiver.diagnostics).font(.caption.monospacedDigit())
                    Text("Processing time is local; it does not measure screen-to-screen delay or audio sync.").font(.caption).foregroundColor(.secondary)
                    if receiver.running {
                        HStack {
                            SystemBroadcastButton().frame(width: 52, height: 52)
                            Text("Start screen broadcast").font(.headline)
                        }
                        Button("Open floating preview") { floating.start() }
                            .buttonStyle(.bordered)
                            .disabled(!floating.canStart)
                        if let message = floating.message {
                            Text(message).font(.caption).foregroundColor(.secondary)
                        }
                        Toggle("Play captured app audio", isOn: Binding(
                            get: { receiver.audioEnabled },
                            set: { receiver.setAudioEnabled($0) }
                        ))
                        Text("Audio preview starts muted. Use a quiet test source to avoid doubled audio.")
                            .font(.caption).foregroundColor(.secondary)
                        Button("Stop preview and broadcast", role: .destructive) { floating.stop(); receiver.stop() }
                            .buttonStyle(.bordered)
                    } else {
                        Button("Prepare preview") {
                            guard !CarPlayBridge.shared.session.carConnected || receiver.carSelected else { return }
                            CarPlayBridge.shared.session.stop()
                            receiver.start()
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(carConnected && !receiver.carSelected)
                    }
                    Text("Microphone samples are ignored. Captured video and audio are not saved.")
                        .font(.caption).foregroundColor(.secondary)
                    Text("Protected video may be blank. Audio sync, rotation and sustained performance are still experimental.")
                        .font(.caption).foregroundColor(.secondary)
                }
                .padding()
            }
            .navigationTitle("Screen mirroring · Debug")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button("Done") { dismiss() } } }
        }
        .onAppear { floating.configure() }
        .onDisappear { floating.stop(); receiver.stop() }
        .onChange(of: scenePhase) { phase in
            if phase == .active { receiver.resumeFromBackground() }
            else { receiver.clearForBackground() }
        }
        .onReceive(connectionCheck) { _ in
            carConnected = CarPlayBridge.shared.session.carConnected
            if carConnected && !receiver.carSelected && receiver.running { floating.stop(); receiver.stop() }
        }
    }
}

private struct SystemBroadcastButton: UIViewRepresentable {
    func makeUIView(context: Context) -> RPSystemBroadcastPickerView {
        let view = RPSystemBroadcastPickerView(frame: CGRect(x: 0, y: 0, width: 52, height: 52))
        view.preferredExtension = "com.alicious.streambox.Broadcast"
        view.showsMicrophoneButton = false
        view.tintColor = .systemTeal
        return view
    }
    func updateUIView(_ uiView: RPSystemBroadcastPickerView, context: Context) {}
}

struct MirrorPreview: UIViewRepresentable {
    let renderer: MirrorRenderer
    func makeUIView(context: Context) -> MirrorPreviewContainer {
        let view = MirrorPreviewContainer()
        view.layer.addSublayer(renderer.displayLayer)
        return view
    }
    func updateUIView(_ uiView: MirrorPreviewContainer, context: Context) { uiView.setNeedsLayout() }
    static func dismantleUIView(_ uiView: MirrorPreviewContainer, coordinator: ()) {
        uiView.layer.sublayers?.forEach { $0.removeFromSuperlayer() }
    }
}

final class MirrorPreviewContainer: UIView {
    override func layoutSubviews() {
        super.layoutSubviews()
        layer.sublayers?.forEach { $0.frame = bounds }
    }
}
#endif
