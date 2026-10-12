import UIKit

/// Loads channel logos scaled to a target size, with an in-memory cache.
final class LogoLoader {
    static let placeholder: UIImage = {
        let configuration = UIImage.SymbolConfiguration(pointSize: 28, weight: .regular)
        return UIImage(systemName: "tv", withConfiguration: configuration) ?? UIImage()
    }()

    private let targetSize: CGSize
    private let cache = NSCache<NSString, UIImage>()
    private let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 10
        return URLSession(configuration: configuration)
    }()

    init(targetSize: CGSize) {
        self.targetSize = targetSize
    }

    /// Calls `completion` on the main queue. A missing, invalid, or failing URL yields nil.
    func image(for urlString: String?, completion: @escaping (UIImage?) -> Void) {
        guard let urlString, let url = URL(string: urlString),
              let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https" else {
            completion(nil)
            return
        }
        if let cached = cache.object(forKey: urlString as NSString) {
            completion(cached)
            return
        }
        let target = targetSize
        session.dataTask(with: url) { [weak self] data, _, _ in
            let image = data.flatMap(UIImage.init(data:)).map { Self.fitted($0, into: target) }
            DispatchQueue.main.async {
                if let image { self?.cache.setObject(image, forKey: urlString as NSString) }
                completion(image)
            }
        }.resume()
    }

    private static func fitted(_ image: UIImage, into target: CGSize) -> UIImage {
        guard image.size.width > 0, image.size.height > 0, target.width > 0, target.height > 0 else { return image }
        let scale = min(target.width / image.size.width, target.height / image.size.height)
        let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
        return UIGraphicsImageRenderer(size: target).image { _ in
            image.draw(in: CGRect(
                x: (target.width - size.width) / 2,
                y: (target.height - size.height) / 2,
                width: size.width,
                height: size.height
            ))
        }
    }
}
