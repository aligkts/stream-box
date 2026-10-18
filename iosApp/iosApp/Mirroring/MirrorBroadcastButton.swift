import ReplayKit
import UIKit

/// The phone Cast tab's start button: Apple's broadcast picker, preset to the StreamBox
/// extension. A tap recognizer that never cancels or delays the picker's own touch arms the
/// car session, so one tap both prepares the receiver and opens the system sheet; the sheet's
/// countdown leaves time to arm. Public API only — the picker's internal button is never tapped
/// programmatically.
final class MirrorBroadcastButton: UIView, UIGestureRecognizerDelegate {
    static let extensionBundleId = "com.alicious.streambox.Broadcast"
    private static let teal = UIColor(red: 0, green: 0.8, blue: 0.75, alpha: 1)

    private let picker = RPSystemBroadcastPickerView(frame: .zero)

    override init(frame: CGRect) {
        super.init(frame: frame)
        picker.preferredExtension = Self.extensionBundleId
        picker.showsMicrophoneButton = false
        picker.tintColor = Self.teal
        picker.frame = bounds
        picker.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        addSubview(picker)

        let tap = UITapGestureRecognizer(target: self, action: #selector(armForCar))
        tap.cancelsTouchesInView = false
        tap.delaysTouchesBegan = false
        tap.delaysTouchesEnded = false
        tap.delegate = self
        addGestureRecognizer(tap)

        // One VoiceOver element; activating it taps the picker at its centre like a finger would.
        isAccessibilityElement = true
        accessibilityTraits = .button
        accessibilityLabel = "Start screen mirroring"
    }

    convenience init() { self.init(frame: CGRect(x: 0, y: 0, width: 56, height: 56)) }

    required init?(coder: NSCoder) { nil }

    @objc private func armForCar() {
        MirrorSession.shared.prepareForCar()
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                           shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
}
