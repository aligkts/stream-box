import ActivityKit
import SwiftUI
import WidgetKit

private let teal = Color(red: 0, green: 0.81, blue: 0.76)

/// Lock Screen and Dynamic Island card for what is playing on the car screen.
struct CarPlaybackLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: CarPlaybackAttributes.self) { context in
            HStack(spacing: 12) {
                Image(systemName: icon(context.state.kind))
                    .font(.system(size: 22, weight: .semibold))
                    .foregroundColor(teal)
                    .frame(width: 40, height: 40)
                    .background(Color.white.opacity(0.08))
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                VStack(alignment: .leading, spacing: 2) {
                    Text(context.state.title).font(.headline).lineLimit(1)
                    Text(status(context.state)).font(.subheadline).foregroundColor(.secondary)
                }
                Spacer()
                Image(systemName: "car.fill").foregroundColor(teal)
            }
            .padding(16)
            .activityBackgroundTint(Color.black.opacity(0.85))
            .activitySystemActionForegroundColor(.white)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image(systemName: icon(context.state.kind)).foregroundColor(teal)
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(context.state.title).font(.headline).lineLimit(1)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    Text(status(context.state)).font(.subheadline).foregroundColor(.secondary)
                }
            } compactLeading: {
                Image(systemName: "car.fill").foregroundColor(teal)
            } compactTrailing: {
                Image(systemName: context.state.isPlaying ? "play.fill" : "pause.fill").foregroundColor(teal)
            } minimal: {
                Image(systemName: "car.fill").foregroundColor(teal)
            }
        }
    }

    private func icon(_ kind: String) -> String {
        switch kind {
        case "cast": return "dot.radiowaves.left.and.right"
        case "video": return "film"
        default: return "tv"
        }
    }

    private func status(_ state: CarPlaybackAttributes.ContentState) -> String {
        state.isPlaying ? "Playing on car" : "Paused on car"
    }
}
