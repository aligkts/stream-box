import Foundation

/// Car-side strings live in CarPlay.strings (EN + TR).
func carString(_ key: String) -> String {
    NSLocalizedString(key, tableName: "CarPlay", bundle: .main, comment: "")
}

func carString(_ key: String, _ arguments: CVarArg...) -> String {
    String(format: carString(key), arguments: arguments)
}
