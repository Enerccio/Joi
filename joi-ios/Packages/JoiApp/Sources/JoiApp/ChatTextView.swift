#if canImport(UIKit)
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// The chat's text field. A `UITextView`, because SwiftUI's `TextField` offers Paste only for text: an image on the pasteboard (a photo copied
/// in Photos, a screenshot, a picture copied in Safari) is pasted as an image of the message instead, each through a temporary file
/// (`onImage`), never decoded into memory here. Up to four lines, then it scrolls; Return makes a new line, as the vertical `TextField` did.
struct ChatTextView: UIViewRepresentable {
    @Binding var text: String
    @Binding var focused: Bool
    let placeholder: String
    /// Images are pasted only when she can see them and there is room for one more.
    let acceptsImages: Bool
    let onImage: @MainActor (URL) -> Void

    static let maxLines: CGFloat = 4

    func makeUIView(context: Context) -> PastingTextView {
        let view = PastingTextView()
        view.delegate = context.coordinator
        view.font = .preferredFont(forTextStyle: .body)
        view.adjustsFontForContentSizeCategory = true
        view.backgroundColor = .secondarySystemBackground
        view.layer.cornerRadius = 8
        view.textContainerInset = UIEdgeInsets(top: 7, left: 4, bottom: 7, right: 4)
        view.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        view.accessibilityLabel = placeholder
        // a button over the keyboard that puts it away (a UITextView is not SwiftUI's focus, so the scroll does not always do it)
        let bar = UIToolbar()
        bar.items = [
            UIBarButtonItem(systemItem: .flexibleSpace),
            UIBarButtonItem(image: UIImage(systemName: "keyboard.chevron.compact.down"), primaryAction: UIAction { [weak view] _ in
                view?.resignFirstResponder()
            }),
        ]
        bar.items?.last?.accessibilityLabel = "Hide the keyboard"
        bar.sizeToFit()
        view.inputAccessoryView = bar
        return view
    }

    func updateUIView(_ view: PastingTextView, context: Context) {
        context.coordinator.parent = self
        if view.text != text { view.text = text }
        view.placeholder.text = placeholder
        view.placeholder.isHidden = !text.isEmpty
        view.acceptsImages = acceptsImages
        view.onImage = onImage
        if focused, !view.isFirstResponder, view.window != nil {
            view.becomeFirstResponder()
        } else if !focused, view.isFirstResponder {
            view.resignFirstResponder()
        }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView view: PastingTextView, context: Context) -> CGSize? {
        let width = proposal.width ?? 200
        let font = view.font ?? .preferredFont(forTextStyle: .body)
        let insets = view.textContainerInset.top + view.textContainerInset.bottom
        let most = font.lineHeight * Self.maxLines + insets
        let fitting = view.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height
        view.isScrollEnabled = fitting > most
        return CGSize(width: width, height: min(max(fitting, font.lineHeight + insets), most))
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    @MainActor final class Coordinator: NSObject, UITextViewDelegate {
        var parent: ChatTextView

        init(_ parent: ChatTextView) { self.parent = parent }

        func textViewDidChange(_ view: UITextView) {
            parent.text = view.text
            (view as? PastingTextView)?.placeholder.isHidden = !view.text.isEmpty
            view.invalidateIntrinsicContentSize()
        }

        func textViewDidBeginEditing(_ view: UITextView) {
            if !parent.focused { parent.focused = true }
        }

        func textViewDidEndEditing(_ view: UITextView) {
            if parent.focused { parent.focused = false }
        }
    }
}

/// A `UITextView` whose Paste takes images too.
final class PastingTextView: UITextView {
    var acceptsImages = false
    var onImage: (@MainActor (URL) -> Void)?
    let placeholder = UILabel()

    override init(frame: CGRect, textContainer: NSTextContainer?) {
        super.init(frame: frame, textContainer: textContainer)
        placeholder.textColor = .placeholderText
        placeholder.font = .preferredFont(forTextStyle: .body)
        placeholder.adjustsFontForContentSizeCategory = true
        placeholder.translatesAutoresizingMaskIntoConstraints = false
        addSubview(placeholder)
        NSLayoutConstraint.activate([
            placeholder.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 9),
            placeholder.topAnchor.constraint(equalTo: topAnchor, constant: 7),
        ])
    }

    required init?(coder: NSCoder) { fatalError("not from a storyboard") }

    /// `hasImages` only detects: it does not read the pasteboard, so it asks nothing of the user.
    private var pastesImages: Bool { acceptsImages && onImage != nil && UIPasteboard.general.hasImages }

    override func canPerformAction(_ action: Selector, withSender sender: Any?) -> Bool {
        if action == #selector(paste(_:)), pastesImages { return true }
        return super.canPerformAction(action, withSender: sender)
    }

    override func paste(_ sender: Any?) {
        guard pastesImages, let onImage else {
            super.paste(sender)
            return
        }
        for provider in UIPasteboard.general.itemProviders {
            PastedImage.load(provider) { url in
                Task { @MainActor in onImage(url) }
            }
        }
    }
}

/// An image of the pasteboard copied to a temporary file. Not on the main actor: the item provider calls back on a queue of its own (a closure
/// made on the main actor would trap there, as `AppleDictation.authorize` did).
enum PastedImage {
    nonisolated static func load(_ provider: NSItemProvider, then done: @escaping @Sendable (URL) -> Void) {
        guard let type = provider.registeredContentTypes.first(where: { $0.conforms(to: .image) }) else { return }
        _ = provider.loadFileRepresentation(for: type, openInPlace: false) { file, _, _ in
            // the file the system gives is gone after this call: keep a copy
            guard let file else { return }
            let copy = FileManager.default.temporaryDirectory
                .appendingPathComponent(UUID().uuidString + "." + (type.preferredFilenameExtension ?? "img"))
            if (try? FileManager.default.copyItem(at: file, to: copy)) != nil { done(copy) }
        }
    }
}
#endif
