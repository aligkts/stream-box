import UIKit
import SwiftUI
import Shared

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    #if DEBUG
    @State private var mirrorLabVisible = false
    #endif
    var body: some View {
        ZStack(alignment: .topTrailing) {
            ComposeView().ignoresSafeArea()
            #if DEBUG
            Button("Mirror lab") { mirrorLabVisible = true }
                .font(.system(size: 12, weight: .semibold))
                .buttonStyle(.bordered)
                .padding(.trailing, 12)
                .padding(.top, 6)
            #endif
        }
        #if DEBUG
        .sheet(isPresented: $mirrorLabVisible) { MirrorLabView() }
        #endif
    }
}
