import Foundation
import JoiClient
import JoiProtocol
import Observation

public struct ChatMessage: Identifiable, Equatable, Sendable {
    public enum Role: Equatable, Sendable {
        case user, joi
        /// Something that happened (the node connected, she woke up), or a note of the server.
        case note
        case error
        /// The line after the last message a summary covers (since 1.16): she no longer gets the messages above it, only the summary.
        case summaryBreak
    }

    public let id: UUID
    public var role: Role
    public var text: String
    /// The turn her words belong to, while they are written (`ref` of her frames).
    public var turn: String?
    public var streaming: Bool
    /// How many images the user sent with the words (since 1.11).
    public var imageCount: Int
    /// How many pictures her tools brought in the turn of her reply (`ChatEntry.toolImages`, since 1.16).
    public var toolImageCount: Int

    public init(role: Role, text: String, turn: String? = nil, streaming: Bool = false, imageCount: Int = 0, toolImageCount: Int = 0, id: UUID = UUID()) {
        self.id = id
        self.role = role
        self.text = text
        self.imageCount = imageCount
        self.toolImageCount = toolImageCount
        self.turn = turn
        self.streaming = streaming
    }
}

/// The conversation: her history, what the user says, her answer as it is written, her voice, her body (what it does as her turns come and
/// go: `AvatarDirector`) and the state of the connection.
@MainActor @Observable
public final class ChatModel: AvatarOutput {
    public enum Status: Equatable, Sendable {
        case connecting
        case connected
        /// The connection was lost; the next try is in this many seconds.
        case reconnecting(seconds: Int)
        /// It could not connect, or it ended for good (revoked, replaced...).
        case offline(String)
    }

    public private(set) var messages: [ChatMessage] = []
    public private(set) var status: Status = .connecting {
        didSet { player?.setOffline(status != .connected && status != .connecting) }
    }
    public private(set) var hasMoreHistory = false
    public let joiID: String
    public let joiName: String

    private let history: HistorySource
    private let link: NodeLink
    private let speech: SpeechPlaying?
    @ObservationIgnored private let player: AnimationPlayer?
    /// The animation she holds as the server last said (`stance` frame, since 1.17), nil for none.
    @ObservationIgnored public private(set) var heldStance: String?
    @ObservationIgnored private var director: AvatarDirector!
    /// What she is doing now (her body's state).
    public private(set) var avatarState: AvatarDirector.State = .idle
    /// The part she is being put in another state for (its id), nil when none: one change at a time, as the node's controls lock.
    public private(set) var switchingPart: String?
    /// Her tasks that wait for the user's answer, the oldest first (the server's `task` frames, since 1.7): the tools the user did not approve
    /// ahead of time. A task that is answered, here or elsewhere, is taken back by the frame that follows.
    public private(set) var questions: [TaskInfo] = []
    /// The files she offered (her `offer_file`, the node tool of the same name), newest last, until the user saves or dismisses them.
    public private(set) var fileOffers: [FileOffer] = []
    /// An offer downloaded: the file on this device, for the user to save or share.
    public private(set) var downloadedOffers: [String: URL] = [:]
    /// The offer being downloaded.
    public private(set) var downloadingOffer: String?
    /// Why the last download failed.
    public private(set) var offerNote: String?
    /// The task being answered now (its id), nil when none.
    public private(set) var answering: String?
    /// Why the last answer was not taken, nil when it was.
    public private(set) var questionNote: String?
    /// The server kept a change of a part: her body is read again.
    @ObservationIgnored public var onPartKept: (@MainActor () -> Void)?
    /// The outfit being put on (its id), nil when none: it ends when the server tells that her body changed, or answers with an error.
    public private(set) var wearingOutfit: String?
    /// Why the last outfit was not put on, nil when it was (or none was tried).
    public private(set) var outfitFailure: String?
    private var outfitRef: String?
    /// Whether privacy mode is on, as the server last said (`privacy` frame, since 1.19): what is said is private and her turns run on a
    /// private model. It changes only by the server's word, here or when it was switched elsewhere.
    public private(set) var privacyOn = false
    /// The id of the switch of privacy mode the server has not answered, nil when none.
    private var privacyRef: String?
    private var partWaiters: [String: CheckedContinuation<PartAnswer, Never>] = [:]
    private var partCounter = 0
    /// The server tells that something changed (`body`, `joi`: the app loads it again).
    @ObservationIgnored public var onServerEvent: (@MainActor (String) -> Void)?
    private var eventTask: Task<Void, Never>?
    /// The turn the user's last words started: only one at a time.
    private var runningTurn: String?
    /// The newest stored message the chat shows (the last of the history, or her last reply): a catch-up looks for anything newer.
    @ObservationIgnored private var newestStored: String?
    /// A turn was running when the connection was lost: her reply is stored on the server, and is fetched when the connection is back.
    @ObservationIgnored private var missedTurn = false
    @ObservationIgnored private var catchUp: Task<Void, Never>?
    /// The pauses between the tries of a catch-up: the server may still be finishing the turn (it goes on without the phone).
    @ObservationIgnored var catchUpDelays: [Duration] = [.zero, .seconds(2), .seconds(5), .seconds(10), .seconds(20), .seconds(40)]
    private var started = false
    /// Whether she can look at an image (`JoiInfo.images`, since 1.11): the app offers no way to attach one when not.
    public private(set) var canSeeImages = false
    /// Files of the images waiting to be sent with the next words, typed (Send) or said (the microphone, the wake word): at most
    /// `maxImages`. They are the app's own copies: deleted once sent.
    public var pendingImages: [URL] = []
    /// The user is sending a message with images (they are uploaded first): one at a time.
    public private(set) var sending = false
    /// Push-to-talk (nil when the app has no speech recognizer): the user's speech as typed words.
    @ObservationIgnored public private(set) var voice: VoiceInput?
    /// The wake word "Hey <her name>" (nil without a recognizer): the user's choices and when it is listened for.
    @ObservationIgnored public private(set) var wake: WakeWordController?

    public init(joiID: String, joiName: String, history: HistorySource, link: NodeLink, speech: SpeechPlaying? = nil,
                player: AnimationPlayer? = nil, roles: JoiAnimations? = nil, dictation: Dictating? = nil,
                wakeDefaults: UserDefaults = .standard) {
        self.joiID = joiID
        self.joiName = joiName
        self.history = history
        self.link = link
        self.speech = speech
        self.player = player
        director = AvatarDirector(output: self, roles: roles)
        speech?.onFinished = { [weak self] in self?.director.speechEnded() }
        player?.onEnded = { [weak self] in self?.director.animationEnded() }
        // talking over her stops her; the words go as typed ones
        voice = dictation.map { dictation in
            // the words go with the images that wait, as Send's do
            VoiceInput(dictation: dictation, send: { [weak self] in await self?.sendWithPending($0) ?? false },
                       beforeListening: { [weak self] in self?.stopSpeaking() },
                       sendDelay: .milliseconds(Int(Self.voiceSendDelay(wakeDefaults) * 1000)))
        }
        wake = voice.map { WakeWordController(name: joiName, voice: $0, defaults: wakeDefaults) }
        voiceDefaults = wakeDefaults
        voiceSendDelay = Self.voiceSendDelay(wakeDefaults)
    }

    /// The setting of how long spoken words wait before they go (`VoiceInput.sendDelay`), seconds.
    static let voiceSendDelayKey = "joi.voice.sendDelay"
    /// The default wait: long enough to read what was heard and stop it.
    public static let defaultVoiceSendDelay: Double = 3
    /// The longest wait the setting offers.
    public static let maxVoiceSendDelay: Double = 15

    @ObservationIgnored private var voiceDefaults: UserDefaults = .standard

    /// How long spoken words wait before they go, seconds (0: at once); the user's setting, kept on the phone.
    public private(set) var voiceSendDelay: Double = ChatModel.defaultVoiceSendDelay

    public func setVoiceSendDelay(_ seconds: Double) {
        let value = min(Self.maxVoiceSendDelay, max(0, seconds))
        voiceSendDelay = value
        voiceDefaults.set(value, forKey: Self.voiceSendDelayKey)
        voice?.sendDelay = .milliseconds(Int(value * 1000))
    }

    private static func voiceSendDelay(_ defaults: UserDefaults) -> Double {
        guard defaults.object(forKey: voiceSendDelayKey) != nil else { return defaultVoiceSendDelay }
        return min(maxVoiceSendDelay, max(0, defaults.double(forKey: voiceSendDelayKey)))
    }

    /// The server's answer to a part the user put in another state.
    public enum PartAnswer: Equatable, Sendable {
        /// Kept on her body; `told` when her reaction is still to come (her turn follows).
        case kept(told: Bool)
        /// Her personality let her decide, and she did not allow it.
        case refused(String?)
        case failed(String)
    }

    /// The user puts a part of her in another state. The server keeps it on the body (so it is the same on every node) and starts her turn
    /// about it; the answer is the only thing that says it was kept. Only one at a time (a second one is `failed` at once), and without an
    /// answer in 20 s it is `failed`.
    public func switchPart(_ part: String, to state: String) async -> PartAnswer {
        guard switchingPart == nil else { return .failed("Another change is on its way.") }
        partCounter += 1
        let id = "p-\(partCounter)"
        switchingPart = part
        let answer = await withCheckedContinuation { (continuation: CheckedContinuation<PartAnswer, Never>) in
            partWaiters[id] = continuation
            Task { [weak self] in
                do {
                    try await self?.link.send(Frame.part(PartSwitch(part: part, state: state), id: id))
                } catch {
                    self?.answerPart(id, .failed(Self.describe(error)))
                }
            }
            Task { [weak self] in
                try? await Task.sleep(for: .seconds(20))
                self?.answerPart(id, .failed("The server did not answer."))
            }
        }
        switchingPart = nil
        if case .kept = answer { onPartKept?() }
        return answer
    }

    /// The user puts an outfit of hers on (since 1.12). The server keeps it for this node's profile and tells her; its answer is the event
    /// `body` (her body is read again, which ends this) or an `error`. One at a time, and without an answer in 20 s it is `outfitFailure`.
    public func wearOutfit(_ id: String) async {
        guard wearingOutfit == nil else { return }
        partCounter += 1
        let ref = "o-\(partCounter)"
        outfitRef = ref
        wearingOutfit = id
        outfitFailure = nil
        do {
            try await link.send(Frame.outfit(OutfitSwitch(outfit: id), id: ref))
        } catch {
            endOutfit(ref, failure: Self.describe(error))
            return
        }
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(20))
            self?.endOutfit(ref, failure: "The server did not answer.")
        }
    }

    /// Asks the server to turn privacy mode on or off (since 1.19). `privacyOn` follows the server's answer to every node; when the user
    /// has no private chat model the answer is an error, shown in the chat.
    public func setPrivacy(_ on: Bool) async {
        partCounter += 1
        let ref = "p-\(partCounter)"
        privacyRef = ref
        do {
            try await link.send(Frame.privacy(PrivacyState(on: on), id: ref))
        } catch {
            privacyRef = nil
            messages.append(ChatMessage(role: .error, text: "Privacy mode was not switched: \(Self.describe(error))"))
        }
    }

    /// Whether there is something of hers to stop: a turn that runs, or her voice.
    public var canStop: Bool { status == .connected && (runningTurn != nil || avatarState == .talking) }

    /// The user stops her: her voice at once, and the turn that runs (what it did not say is dropped; a stopped greeting stays due).
    public func stopHer() async {
        stopSpeaking()
        guard let turn = runningTurn else { return }
        do {
            try await link.send(Frame.stop(Stop(turn: turn)))
        } catch {
            messages.append(ChatMessage(role: .error, text: "Not stopped: \(Self.describe(error))"))
        }
    }

    /// The user asks her to greet them, with every event that waits for her (since 1.23): the server starts the turn.
    public func greetMe() async {
        do {
            try await link.send(Frame.greet())
        } catch {
            messages.append(ChatMessage(role: .error, text: "She was not asked: \(Self.describe(error))"))
        }
    }

    private func endOutfit(_ ref: String?, failure: String?) {
        guard let ref, ref == outfitRef else { return }
        outfitRef = nil
        wearingOutfit = nil
        outfitFailure = failure
    }

    private func answerPart(_ id: String?, _ answer: PartAnswer) {
        guard let id, let waiter = partWaiters.removeValue(forKey: id) else { return }
        waiter.resume(returning: answer)
    }

    public enum TaskAnswer: Equatable, Sendable {
        case approve
        /// This task and every later one of its tool.
        case approveAlways
        case deny
    }

    /// The user answers a task of hers that waits. One at a time. A task that was answered elsewhere already (409) is simply taken back.
    public func answer(_ task: TaskInfo, _ answer: TaskAnswer) async {
        guard answering == nil else { return }
        answering = task.id
        questionNote = nil
        defer { answering = nil }
        do {
            switch answer {
            case .approve: _ = try await history.approveTask(joiID, task.id, always: false)
            case .approveAlways: _ = try await history.approveTask(joiID, task.id, always: true)
            case .deny: _ = try await history.denyTask(joiID, task.id, reason: nil)
            }
            questions.removeAll { $0.id == task.id }
        } catch let error as ServerError where error.status == 409 {
            questions.removeAll { $0.id == task.id }
        } catch {
            questionNote = Self.describe(error)
        }
    }

    private func take(_ task: TaskInfo) {
        if task.status == "waiting" {
            if !questions.contains(where: { $0.id == task.id }) { questions.append(task) }
        } else {
            questions.removeAll { $0.id == task.id }
        }
    }

    public func setCanSeeImages(_ value: Bool) {
        canSeeImages = value
    }

    /// The animations chosen in her dialog changed.
    public func setRoles(_ roles: JoiAnimations?) {
        director.roles(roles)
    }

    /// A body is shown (or her stance changed): she holds her stance when this body has its animation, else none.
    public func bodyShown() {
        if let stance = heldStance, player?.has(stance) ?? true {
            director.stance(stance)
        } else {
            director.stance(nil)
        }
    }

    /// Loads her history, starts listening to the connection and connects it. Call again to try again after `offline`.
    public func start() async {
        if eventTask == nil {
            eventTask = Task { [link] in
                for await event in link.events {
                    self.apply(event)
                }
            }
        }
        if messages.isEmpty {
            await loadHistory()
        }
        if started == false {
            started = true
            director.start()
        }
        status = .connecting
        do {
            _ = try await link.connect()
            status = .connected
        } catch {
            status = .offline(Self.describe(error))
        }
    }

    public func stop() async {
        voice?.cancel()
        eventTask?.cancel()
        eventTask = nil
        speech?.stop()
        player?.onEnded = nil
        await link.close()
    }

    /// The user says something. Nothing is kept for later when it is not connected: it fails and they say it again.
    ///
    /// `images` are files of photos (the camera's, the library's): each is made ready (`ImagePreparer`: upright, at most 1568 pixels,
    /// JPEG), uploaded and sent with the words (at most four); a message may have only images. Returns whether it was sent
    /// (when not, the text is for the user to keep in the field and the reason is in the chat).
    @discardableResult
    public func send(_ text: String, images: [URL] = []) async -> Bool {
        let words = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !words.isEmpty || !images.isEmpty, !sending else { return false }
        guard images.count <= Self.maxImages else {
            messages.append(ChatMessage(role: .error, text: "Not sent: at most \(Self.maxImages) images go with one message."))
            return false
        }
        var ids: [String] = []
        if !images.isEmpty {
            guard canSeeImages else {
                messages.append(ChatMessage(role: .error, text: "Not sent: \(joiName) cannot look at images (she has no model that sees)."))
                return false
            }
            sending = true
            defer { sending = false }
            do {
                for image in images {
                    let ready = try ImagePreparer.prepare(image)
                    defer { try? FileManager.default.removeItem(at: ready) }
                    ids.append(try await history.uploadImage(joiID, file: ready).id)
                }
            } catch {
                messages.append(ChatMessage(role: .error, text: "Not sent: " + Self.describe(error)))
                return false
            }
        }
        speech?.stop()
        director.speechEnded() // what she was saying is over
        director.expectSpeech(speech != nil)
        messages.append(ChatMessage(role: .user, text: words, imageCount: ids.count))
        do {
            let turn = try await link.say(words, speak: true, reasoning: nil, withEvents: nil, images: ids.isEmpty ? nil : ids)
            runningTurn = turn
            messages.append(ChatMessage(role: .joi, text: "", turn: turn, streaming: true))
            return true
        } catch {
            messages.append(ChatMessage(role: .error, text: "Not sent: " + Self.describe(error)))
            return false
        }
    }

    /// Adds an image to those waiting to be sent; false (the caller keeps or deletes the file) when `maxImages` already wait.
    @discardableResult
    public func attach(_ file: URL) -> Bool {
        guard pendingImages.count < Self.maxImages else { return false }
        pendingImages.append(file)
        return true
    }

    /// The user's words, typed or said, with the images that wait (`pendingImages`): the same as `send`, with the same limits. The images
    /// leave the waiting row at once (those attached meanwhile stay) and are deleted once sent; when the message was not sent they wait
    /// again. A message of only images goes when nothing is typed; a talk that heard nothing sends nothing (`VoiceInput`), the images wait.
    @discardableResult
    public func sendWithPending(_ text: String) async -> Bool {
        let files = pendingImages
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !files.isEmpty, !sending else { return false }
        pendingImages = []
        if await send(text, images: files) {
            for file in files { try? FileManager.default.removeItem(at: file) }
            return true
        }
        pendingImages = files + pendingImages
        return false
    }

    /// Barge-in: what she was saying is dropped.
    public func stopSpeaking() {
        speech?.stop()
        director.speechEnded()
    }

    /// What goes with one message at most (`ChatRequest.MAX_IMAGES`).
    public static let maxImages = 4

    // MARK: history

    private func loadHistory() async {
        do {
            let page = try await history.history(joiID, limit: Self.historyWindow, before: nil)
            messages = Self.messages(of: page.messages)
            hasMoreHistory = page.more
            newestStored = page.messages.last?.id
        } catch {
            messages.append(ChatMessage(role: .error, text: "The history could not be loaded: " + Self.describe(error)))
        }
    }

    /// How many messages of her history the chat starts with (the server's default since 1.16).
    static let historyWindow = 500

    static func messages(of entries: [ChatEntry]) -> [ChatMessage] {
        var out: [ChatMessage] = []
        // the line goes after the last message a summary covers
        let lastSummarized = entries.lastIndex { $0.summarized == true }
        for (index, entry) in entries.enumerated() {
            switch entry.type {
            case "user":
                let count = entry.images?.count ?? 0
                // a message of only images may come with no text at all
                let text = entry.text ?? ""
                if !text.isEmpty || count > 0 { out.append(ChatMessage(role: .user, text: text, imageCount: count)) }
            case "log":
                if let text = entry.text { out.append(ChatMessage(role: .note, text: text)) }
            default:
                // an event she was told: what happened, and her answer to it
                out.append(ChatMessage(role: .note, text: eventNote(entry.event ?? entry.type)))
            }
            let pictures = entry.toolImages?.count ?? 0
            if let reply = entry.reply, !reply.isEmpty {
                out.append(ChatMessage(role: .joi, text: reply, toolImageCount: pictures))
            } else if pictures > 0 {
                out.append(ChatMessage(role: .joi, text: "", toolImageCount: pictures))
            }
            if index == lastSummarized {
                out.append(ChatMessage(role: .summaryBreak, text: "Summarized above: no longer sent to her"))
            }
        }
        return out
    }

    // MARK: what the connection tells

    func apply(_ event: NodeConnection.Event) {
        switch event {
        case .connecting:
            status = .connecting
        case .disconnected, .retrying(_):
            // the server tells again what waits when the connection is back, and what was answered meanwhile is not asked twice
            questions = []
            if case .retrying(let seconds) = event {
                status = .reconnecting(seconds: seconds)
            }
            endRunningTurn(note: "The connection was lost.")
        case .reconnected:
            status = .connected
            if missedTurn { catchUpMissed() }
        case .closed(let code, let reason):
            questions = []
            status = .offline(reason.isEmpty ? "Closed (\(code))" : reason)
        case .frame(let incoming):
            apply(incoming)
        }
    }

    private func apply(_ incoming: NodeConnection.Incoming) {
        switch incoming.data {
        case .turn(let start):
            // a turn the server started (she woke up, the user is back): her words come with this id
            runningTurn = start.turn
            messages.append(ChatMessage(role: .joi, text: "", turn: start.turn, streaming: true))
            director.turnStarted(start.turn, cause: start.cause, speak: speech != nil)
        case .text(let delta):
            if let turn = incoming.ref { director.text(turn, delta.delta) }
        case .reply(let reply):
            newestStored = reply.messageId
            if let turn = incoming.ref { director.reply(turn, reply) }
        case .audio(let chunk):
            if let turn = incoming.ref { director.audio(turn, chunk) } else { speech?.enqueue(chunk) }
        case .done(let done):
            newestStored = done.messageId
            director.done(incoming.ref)
        case .partKept(let kept):
            answerPart(incoming.ref, .kept(told: kept.told))
        case .partRefused(let refused):
            answerPart(incoming.ref, .refused(refused.reason))
        case .error(let error):
            if let ref = incoming.ref, partWaiters[ref] != nil {
                answerPart(ref, .failed(error.message))
            } else if let ref = incoming.ref, ref == outfitRef {
                endOutfit(ref, failure: error.message)
            } else if let ref = incoming.ref, ref == privacyRef {
                // no private model: the mode stays as it is, and the user is told why
                privacyRef = nil
                messages.append(ChatMessage(role: .error, text: error.message))
            } else {
                director.failed(incoming.ref, error)
            }
        case .animation(let play):
            director.gesture(play.animation, loop: play.loop ?? false)
        case .stance(let stance):
            heldStance = stance.animation
            bodyShown()
        case .mood(let mood):
            player?.setMood(mood)
        case .privacy(let privacy):
            privacyOn = privacy.on
            privacyRef = nil
        case .expression(let shown):
            player?.showExpression(shown)
        case .event(let event):
            // her body was read again: the outfit is on
            if event.name == "body" { endOutfit(outfitRef, failure: nil) }
            // a turn this phone left running is stored now
            if event.name == "history" {
                missedTurn = true
                catchUpMissed()
            }
            onServerEvent?(event.name)
        case .task(let task):
            take(task)
        case .log(let log):
            messages.append(ChatMessage(role: .note, text: log.text))
        default:
            break // the rest is the app's later stages
        }
    }

    // MARK: what the director shows (her words come when her body lets them)

    public func play(_ animation: String?, loop: Bool) {
        player?.play(animation, loop: loop)
    }

    public func text(turn: String, delta: String) {
        withTurn(turn) { $0.text += delta }
    }

    public func reply(turn: String, reply: ChatReply) {
        withTurn(turn) { $0.text = reply.text }
    }

    public func speak(turn: String, chunk: AudioChunk) {
        speech?.enqueue(chunk)
    }

    public func done(turn: String?) {
        finish(turn)
    }

    public func failed(turn: String?, error: ApiError) {
        finish(turn)
        messages.append(error.code == "stopped" ? ChatMessage(role: .note, text: "Stopped") : ChatMessage(role: .error, text: error.message))
    }

    public func state(_ state: AvatarDirector.State) {
        avatarState = state
        // her voice is not heard as the wake word
        voice?.suspend(state == .talking)
        // her eyes follow what she does: shut while she sleeps (slowly as she falls asleep), open again as she wakes up
        switch state {
        case .sleeping: player?.setEyes("closed", seconds: 0.4)
        case .fallingAsleep: player?.setEyes("closed", seconds: 3)
        case .wakingUp: player?.setEyes("auto", seconds: 1.5)
        default: player?.setEyes("auto", seconds: 0.25)
        }
    }

    /// Her message of that turn (made when a frame comes first, as after a turn the server started).
    private func withTurn(_ turn: String?, _ change: (inout ChatMessage) -> Void) {
        guard let turn else { return }
        if let index = messages.lastIndex(where: { $0.role == .joi && $0.turn == turn }) {
            change(&messages[index])
        } else {
            var message = ChatMessage(role: .joi, text: "", turn: turn, streaming: true)
            change(&message)
            messages.append(message)
        }
    }

    private func finish(_ turn: String?) {
        guard let turn, let index = messages.lastIndex(where: { $0.turn == turn }) else { return }
        messages[index].streaming = false
        if messages[index].role == .joi, messages[index].text.isEmpty {
            messages.remove(at: index) // she said nothing (a turn that was only a tool, or an event she did not answer)
        }
        if runningTurn == turn { runningTurn = nil }
    }

    private func endRunningTurn(note: String) {
        director.disconnected()
        for id in Array(partWaiters.keys) { answerPart(id, .failed("The connection was lost.")) }
        endOutfit(outfitRef, failure: "The connection was lost.")
        guard let turn = runningTurn else { return }
        finish(turn)
        messages.append(ChatMessage(role: .note, text: note))
        missedTurn = true
    }

    /// After a turn was cut off by a lost connection: the history is read again until it has her stored reply (the server finishes the
    /// turn without the phone, so it may come a while later), and the chat is shown as stored. Not while the user's next turn runs.
    private func catchUpMissed() {
        catchUp?.cancel()
        catchUp = Task { [weak self] in
            guard let delays = self?.catchUpDelays else { return }
            for delay in delays {
                if delay > .zero { try? await Task.sleep(for: delay) }
                guard !Task.isCancelled, let self, self.missedTurn else { return }
                if self.runningTurn != nil || self.sending { continue }
                guard let page = try? await self.history.history(self.joiID, limit: Self.historyWindow, before: nil) else { continue }
                guard !Task.isCancelled, self.runningTurn == nil, !self.sending else { continue }
                if let last = page.messages.last?.id, last != self.newestStored {
                    self.messages = Self.messages(of: page.messages)
                    self.hasMoreHistory = page.more
                    self.newestStored = last
                    self.missedTurn = false
                    return
                }
            }
            self?.missedTurn = false
        }
    }

    /// An event the server told her (`node.first_boot`, `node.part_switched`...) as a line for the user.
    static func eventNote(_ name: String) -> String {
        let kind = name.hasPrefix("node.") ? String(name.dropFirst("node.".count)) : name
        switch kind {
        case "connected": return "Connected"
        case "first_boot": return "She wakes up for the first time"
        case "summary_created": return "She went over the past"
        case "part_switched": return "Her look was changed"
        case "task_ended": return "A task of hers ended"
        case "looking_glass_entered": return "Moved to the Looking Glass"
        case "looking_glass_exited": return "Back from the Looking Glass"
        default:
            let words = kind.replacingOccurrences(of: "_", with: " ").replacingOccurrences(of: ".", with: " ")
            return words.prefix(1).uppercased() + words.dropFirst()
        }
    }

    static func describe(_ error: Error) -> String {
        if let error = error as? ServerError { return error.message }
        if let error = error as? ChannelClosed { return error.reason.isEmpty ? "closed (\(error.code))" : error.reason }
        if error is NodeConnectionError { return "no connection" }
        return error.localizedDescription
    }

    // MARK: files she offers

    /// The node tool the app offers her: the server calls it when she offers a file of her workspace (protocol 1.22).
    public static let fileOfferTool = ToolDefinition(name: "offer_file",
        description: "Shows the user a file of your workspace they can save on this device. Do not call it: use your function offer_file, which calls it.",
        parameters: ["type": .string("object")], tier: .allow)

    /// A call of a tool of this node: an offer of a file is shown and answered at once; anything else is not a tool here.
    public func handleTool(_ call: ToolCall) -> ToolResult {
        guard call.tool == Self.fileOfferTool.name else {
            return ToolResult(callId: call.callId, ok: false, content: "This node has no tool \(call.tool)", error: "unknown_tool")
        }
        guard let bytes = try? JoiJSON.makeEncoder().encode(JSONValue.object(call.arguments)),
              let offer = try? JoiJSON.makeDecoder().decode(FileOffer.self, from: bytes),
              offer.path.hasPrefix("/api/") else {
            return ToolResult(callId: call.callId, ok: false, content: "Not an offer of a file: use the function offer_file.", error: "bad_arguments")
        }
        fileOffers.removeAll { $0.offer == offer.offer }
        fileOffers.append(offer)
        return ToolResult(callId: call.callId, ok: true, content: "Shown to the user (\(JoiClient.safeName(offer.name)), "
                          + ByteCountFormatter.string(fromByteCount: Int64(offer.size), countStyle: .file) + "): they save it where they want, or dismiss it.")
    }

    /// Downloads an offer into the app's caches, so that the user can save or share it.
    public func download(_ offer: FileOffer, into folder: URL = FileManager.default.temporaryDirectory.appendingPathComponent("offers")) async {
        guard downloadingOffer == nil else { return }
        downloadingOffer = offer.offer
        offerNote = nil
        defer { downloadingOffer = nil }
        do {
            downloadedOffers[offer.offer] = try await history.offeredFile(offer, into: folder)
        } catch {
            offerNote = Self.describe(error)
        }
    }

    /// The user is done with an offer (saved it or does not want it): it goes, with its downloaded copy.
    public func dismiss(_ offer: FileOffer) {
        fileOffers.removeAll { $0.offer == offer.offer }
        if let file = downloadedOffers.removeValue(forKey: offer.offer) {
            try? FileManager.default.removeItem(at: file.deletingLastPathComponent())
        }
        offerNote = nil
    }
}
