import AVFoundation
import PhotosUI
import Shared
import UIKit
import UniformTypeIdentifiers

/// Opens Files or Photos and copies the picked videos into Application Support/Videos, where the
/// shared code finds them by file name. Neither picker needs a permission prompt.
final class LocalVideoImporter: NSObject, UIDocumentPickerDelegate, PHPickerViewControllerDelegate {
    static let shared = LocalVideoImporter()

    private let work = DispatchQueue(label: "streambox.video-import")

    func install() {
        LocalVideoImport.shared.pickFromFiles = { [weak self] in self?.presentFiles() }
        LocalVideoImport.shared.pickFromPhotos = { [weak self] in self?.presentPhotos() }
    }

    // MARK: Pickers

    private func presentFiles() {
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.movie], asCopy: true)
        picker.allowsMultipleSelection = true
        picker.delegate = self
        present(picker)
    }

    private func presentPhotos() {
        var configuration = PHPickerConfiguration()
        configuration.filter = .videos
        configuration.selectionLimit = 0
        configuration.preferredAssetRepresentationMode = .current
        let picker = PHPickerViewController(configuration: configuration)
        picker.delegate = self
        present(picker)
    }

    private func present(_ controller: UIViewController) {
        let window = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .filter { $0.session.role == .windowApplication }
            .compactMap { $0.keyWindow ?? $0.windows.first }
            .first
        var top = window?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        top?.present(controller, animated: true)
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        LocalVideoBridge.shared.importStarted()
        work.async {
            // asCopy hands over temporary copies we may move.
            let failures = urls.filter { !self.store($0, title: $0.deletingPathExtension().lastPathComponent, move: true) }
            self.finish(anyFailed: !failures.isEmpty)
        }
    }

    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
        LocalVideoBridge.shared.importFinished(anyFailed: false)
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard !results.isEmpty else {
            LocalVideoBridge.shared.importFinished(anyFailed: false)
            return
        }
        LocalVideoBridge.shared.importStarted()
        let group = DispatchGroup()
        var failed = false
        let lock = NSLock()
        for result in results {
            let provider = result.itemProvider
            let title = provider.suggestedName ?? "Video"
            group.enter()
            provider.loadFileRepresentation(forTypeIdentifier: UTType.movie.identifier) { url, _ in
                // The file only exists inside this callback, so copy it before returning.
                let ok = url.map { self.store($0, title: title, move: false) } ?? false
                if !ok { lock.lock(); failed = true; lock.unlock() }
                group.leave()
            }
        }
        group.notify(queue: work) { self.finish(anyFailed: failed) }
    }

    // MARK: Storage

    static func directory() throws -> URL {
        let base = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true
        )
        var directory = base.appendingPathComponent("Videos", isDirectory: true)
        if !FileManager.default.fileExists(atPath: directory.path) {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            // Large files the user can re-import; keep them out of iCloud backups.
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? directory.setResourceValues(values)
        }
        return directory
    }

    /// Copies (or moves) one video into storage and registers it. Returns false if it can't be played.
    private func store(_ source: URL, title: String, move: Bool) -> Bool {
        do {
            let ext = source.pathExtension.isEmpty ? "mov" : source.pathExtension.lowercased()
            let fileName = "\(UUID().uuidString).\(ext)"
            let target = try Self.directory().appendingPathComponent(fileName)
            if move {
                try FileManager.default.moveItem(at: source, to: target)
            } else {
                try FileManager.default.copyItem(at: source, to: target)
            }
            let asset = AVURLAsset(url: target)
            guard asset.isPlayable else {
                try? FileManager.default.removeItem(at: target)
                return false
            }
            let seconds = CMTimeGetSeconds(asset.duration)
            let duration = seconds.isFinite ? Int64(seconds * 1000) : 0
            let size = (try? FileManager.default.attributesOfItem(atPath: target.path)[.size] as? NSNumber)?.int64Value ?? 0
            DispatchQueue.main.async {
                LocalVideoBridge.shared.imported(title: title, fileName: fileName, durationMillis: duration, sizeBytes: size)
            }
            return true
        } catch {
            return false
        }
    }

    private func finish(anyFailed: Bool) {
        DispatchQueue.main.async { LocalVideoBridge.shared.importFinished(anyFailed: anyFailed) }
    }
}
