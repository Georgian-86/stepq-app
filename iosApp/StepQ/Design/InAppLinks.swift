import SafariServices
import SwiftUI
import Shared

/// Every link in StepQ opens inside the app. Installed once at the root as SwiftUI's
/// `openURL` action, so `Link`s and links in `Text` all come here:
/// - web pages open in an in-app browser (SFSafariViewController) over whatever is on screen,
///   with a Done button that comes straight back;
/// - an email to StepQ opens the Help form instead of the Mail app.
/// Anything else (a phone number) is left to iOS.
@MainActor
enum InAppLinks {
    nonisolated static func action(model: AppModel) -> OpenURLAction {
        OpenURLAction { url in
            // SwiftUI calls this on the main thread.
            MainActor.assumeIsolated {
                switch url.scheme?.lowercased() {
                case "http", "https":
                    if isContactForm(url) {
                        presentHelp(model: model, topic: .privacy)
                    } else {
                        present(browser(for: url))
                    }
                    return .handled
                case "mailto":
                    presentHelp(model: model, topic: HelpTopicChoice.forEmail(url.absoluteString))
                    return .handled
                default:
                    return .systemAction
                }
            }
        }
    }

    static func browser(for url: URL) -> UIViewController {
        let config = SFSafariViewController.Configuration()
        config.entersReaderIfAvailable = false
        let safari = SFSafariViewController(url: url, configuration: config)
        safari.preferredControlTintColor = UIColor(Palette.deep)
        safari.dismissButtonStyle = .done
        return safari
    }

    static func presentHelp(model: AppModel, topic: HelpTopicChoice) {
        let host = UIHostingController(rootView: AnyView(EmptyView()))
        host.rootView = AnyView(
            NavigationStack {
                HelpFormView(topic: topic, onClose: { [weak host] in host?.dismiss(animated: true) })
            }
            .environment(model)
            .tint(Palette.deep)
        )
        present(host)
    }

    /// The site's "Connect with the founder" form: in the app the Help form does that job.
    static func isContactForm(_ url: URL) -> Bool {
        guard let host = url.host?.lowercased(), host == "stepq.in" || host == "www.stepq.in" else { return false }
        return (url.query ?? "").split(separator: "&").contains("modal=founder")
    }

    /// Shows [controller] over the top-most screen, so it works from inside sheets too.
    static func present(_ controller: UIViewController) {
        let window = UIApplication.shared.connectedScenes
            .compactMap { ($0 as? UIWindowScene)?.keyWindow }
            .first
        guard var top = window?.rootViewController else { return }
        while let next = top.presentedViewController, !next.isBeingDismissed { top = next }
        top.present(controller, animated: true)
    }
}

/// What a message from Help is about. The keys match app.support_requests.topic.
enum HelpTopicChoice: String, CaseIterable, Identifiable {
    case help, bug, idea, account, privacy, grievance, other

    var id: String { rawValue }

    var label: String {
        switch self {
        case .help: return "I need help"
        case .bug: return "Something isn't working"
        case .idea: return "An idea for StepQ"
        case .account: return "My account"
        case .privacy: return "My data and privacy"
        case .grievance: return "A complaint (grievance officer)"
        case .other: return "Something else"
        }
    }

    static func forEmail(_ mailto: String) -> HelpTopicChoice {
        let m = (mailto.removingPercentEncoding ?? mailto).lowercased()
        if m.contains("grievance") { return .grievance }
        if m.contains("data") || m.contains("privacy") { return .privacy }
        if m.contains("feedback") { return .idea }
        return .help
    }
}

/// Help and feedback inside the app. The message reaches the StepQ team through Supabase
/// (app.support_requests, listed in the admin dashboard) and the reply comes by email.
struct HelpFormView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var topic: HelpTopicChoice
    /// Set when the form was opened from a link over another screen: closes it.
    var onClose: (() -> Void)?
    @State private var message = ""
    @State private var busy = false
    @State private var error: String?
    @State private var sent = false

    private var appVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    var body: some View {
        Form {
            if sent {
                Section {
                    Label("Thanks, we've got it", systemImage: "checkmark.circle.fill").foregroundStyle(Palette.deep)
                    Text("The StepQ team will reply to \(model.api.email() ?? "your email"), usually within 2 working days.")
                        .font(Typo.body)
                    if topic == .grievance {
                        Text("We acknowledge complaints within 24 hours and resolve them within 15 days. Content that shows you nude or impersonates you is taken down within 24 hours.")
                            .font(Typo.small).foregroundStyle(Palette.muted)
                    }
                }
                Section { Button("Done") { close() } }
            } else if model.api.email() == nil {
                Section {
                    Text("Log in to write to the StepQ team from here. You can also email \(Legal.supportEmail) from any email app.")
                        .font(Typo.body)
                }
            } else {
                Section("What's it about?") {
                    Picker("Topic", selection: $topic) {
                        ForEach(HelpTopicChoice.allCases) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.inline)
                    .labelsHidden()
                }
                if topic == .grievance {
                    Section {
                        Text("This goes to StepQ's Grievance Officer. For a post, include the author's username, what it says and roughly when it was posted.")
                            .font(Typo.small)
                        Link("How complaints are handled", destination: Legal.grievance).font(Typo.smallStrong)
                    }
                }
                Section {
                    TextEditor(text: $message)
                        .frame(minHeight: 160)
                        .onChange(of: message) { _, new in
                            if new.count > 4000 { message = String(new.prefix(4000)) }
                            error = nil
                        }
                } header: {
                    Text("Your message")
                } footer: {
                    Text("We reply to \(model.api.email() ?? "your email"). We'll see your username, the topic, this message and that you're on iOS \(appVersion). Nothing else about your phone.")
                }
                if let error {
                    Section { NoticeText(text: error) }
                }
                Section {
                    Button {
                        Task { await send() }
                    } label: {
                        if busy { ProgressView() } else { Text("Send").frame(maxWidth: .infinity) }
                    }
                    .disabled(busy || message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
        .navigationTitle(sent ? "Sent" : "Help and feedback")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if onClose != nil {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { close() } }
            }
        }
    }

    private func close() {
        if let onClose { onClose() } else { dismiss() }
    }

    private func send() async {
        if let problem = model.api.helpMessageProblem(message: message) {
            error = problem
            return
        }
        busy = true
        defer { busy = false }
        do {
            try await model.api.sendHelpMessage(topic: topic.rawValue, message: message.trimmingCharacters(in: .whitespacesAndNewlines), appVersion: appVersion)
            sent = true
        } catch {
            self.error = error.localizedDescription
        }
    }
}
