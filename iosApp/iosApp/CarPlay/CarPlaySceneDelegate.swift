import AVFoundation
import CarPlay
import UIKit

@available(iOS 26.4, *)
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate, CPSessionConfigurationDelegate {
    var interfaceController: CPInterfaceController?

    private var sessionConfiguration: CPSessionConfiguration?
    // Task 1 verification only; replaced by PlaybackSession in Task 5.
    private var probePlayer: AVPlayer?

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didConnect interfaceController: CPInterfaceController
    ) {
        self.interfaceController = interfaceController
        let configuration = CPSessionConfiguration(delegate: self)
        sessionConfiguration = configuration
        NSLog("[StreamBox/CarPlay] connected supportsVideoPlayback=%d", configuration.supportsVideoPlayback ? 1 : 0)

        let item = CPListItem(text: "Test stream", detailText: nil)
        item.playbackConfiguration = CPPlaybackConfiguration(
            preferredPresentation: .video,
            playbackAction: .play,
            elapsedTime: .zero,
            duration: .zero
        )
        item.handler = { [weak self] _, completion in
            self?.playProbe()
            completion()
        }
        let template = CPListTemplate(title: "StreamBox", sections: [CPListSection(items: [item])])
        interfaceController.setRootTemplate(template, animated: false, completion: nil)
    }

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didDisconnectInterfaceController interfaceController: CPInterfaceController
    ) {
        probePlayer?.pause()
        probePlayer = nil
        sessionConfiguration = nil
        self.interfaceController = nil
    }

    private func playProbe() {
        guard let url = URL(string: "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8") else { return }
        let player = AVPlayer(url: url)
        probePlayer = player
        player.play()
        NSLog("[StreamBox/CarPlay] probe playback started")
    }
}
