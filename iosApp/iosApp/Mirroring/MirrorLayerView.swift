import SwiftUI
import UIKit

/// Hosts the receiver's display layer; used by the Debug lab and the car window.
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
