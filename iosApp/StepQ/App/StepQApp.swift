import SwiftUI
import Shared

@main
struct StepQApp: App {
    @State private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.health)
                .environment(model.store)
                .tint(Palette.deep)
                // Every link opens inside the app: web pages in an in-app browser, emails to
                // StepQ in the Help form (see InAppLinks).
                .environment(\.openURL, InAppLinks.action(model: model))
                // Email confirmation, password reset and web sign-in links: stepq://auth-callback?code=…
                .onOpenURL { url in model.open(url) }
        }
    }
}
