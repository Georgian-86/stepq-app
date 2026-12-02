import SwiftUI

/// StepQ's streak mark: a runner mid-stride with speed lines, in place of a flame.
/// Tinted by the surrounding foreground style and sized to the text beside it.
struct StreakRunner: View {
    @ScaledMetric(relativeTo: .body) private var size: CGFloat = 16

    var body: some View {
        Image("streak-runner")
            .renderingMode(.template)
            .resizable()
            .scaledToFit()
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}
