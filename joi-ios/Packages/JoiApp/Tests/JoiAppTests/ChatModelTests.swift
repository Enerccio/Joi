import Foundation
import Testing
import JoiClient
import JoiProtocol
@testable import JoiApp

final class FakeLink: NodeLink, @unchecked Sendable {
    let events: AsyncStream<NodeConnection.Event>
    private let continuation: AsyncStream<NodeConnection.Event>.Continuation
    private let lock = NSLock()
    private var said: [String] = []
    private var sentImages: [[String]?] = []
    private var frames: [Frame] = []
    var connectError: Error?
    var sayError: Error?
    private(set) var closed = false

    init() {
        (events, continuation) = AsyncStream.makeStream(of: NodeConnection.Event.self)
    }

    var sentWords: [String] { lock.withLock { said } }
    var sentImageIDs: [[String]?] { lock.withLock { sentImages } }
    var sentFrames: [Frame] { lock.withLock { frames } }

    func connect() async throws -> Welcome {
        if let connectError { throw connectError }
        return Welcome(protocol: "1.8", server: "joi-server", version: "dev", session: "s1", joi: JoiSummary(id: "j1", name: "Joi"), heartbeatSeconds: 30)
    }

    func say(_ text: String, speak: Bool?, reasoning: Bool?, withEvents: Bool?, images: [String]?) async throws -> String {
        if let sayError { throw sayError }
        return lock.withLock { said.append(text); sentImages.append(images); return "t\(said.count)" }
    }

    func send(_ frame: Frame) async throws {
        if let sayError { throw sayError }
        lock.withLock { frames.append(frame) }
    }

    func close() async { closed = true }

    func tell(_ event: NodeConnection.Event) { continuation.yield(event) }
}

struct FakeHistory: HistorySource {
    var page = ChatHistory(messages: [], more: false)
    var error: Error?
    var uploadError: Error?

    func uploadImage(_ joi: String, file: URL) async throws -> ImageUpload {
        if let uploadError { throw uploadError }
        return ImageUpload(id: "img-" + file.pathExtension, mimeType: "image/jpeg", size: Int((try? Data(contentsOf: file).count) ?? 0), width: 1, height: 1)
    }

    func history(_ joi: String, limit: Int, before: String?) async throws -> ChatHistory {
        if let error { throw error }
        return page
    }
}

@MainActor final class FakeSpeech: SpeechPlaying {
    var chunks: [AudioChunk] = []
    var stops = 0
    var onFinished: (@MainActor () -> Void)?
    func enqueue(_ chunk: AudioChunk) { chunks.append(chunk) }
    func stop() { stops += 1 }
}

@MainActor final class FakePlayer: AnimationPlayer {
    var played: [String] = []
    var offline = false
    var eyes: [String] = []
    var moods: [MoodState?] = []
    var onEnded: (@MainActor () -> Void)?
    /// The animations of the body shown; nil for any.
    var animations: Set<String>?
    func has(_ animation: String) -> Bool { animations?.contains(animation) ?? true }
    func setEyes(_ eyes: String, seconds: Double) { self.eyes.append("\(eyes) \(seconds)") }
    func setMood(_ mood: MoodState?) { moods.append(mood) }
    func play(_ animation: String?, loop: Bool) { played.append("\(animation ?? "rest")\(loop ? " loop" : "")") }
    func setOffline(_ offline: Bool) { self.offline = offline }
}

@MainActor @Suite struct ChatModelTests {
    let link = FakeLink()
    let speech = FakeSpeech()

    /// Settings of a phone whose spoken words go at once (the app's default holds them 3 s).
    static func sendAtOnce() -> UserDefaults {
        let defaults = UserDefaults(suiteName: "joi-test-\(UUID().uuidString)")!
        defaults.set(0.0, forKey: ChatModel.voiceSendDelayKey)
        return defaults
    }

    @Test func spokenWordsWaitThreeSecondsByDefaultAndTheSettingIsKept() {
        let defaults = UserDefaults(suiteName: "joi-test-\(UUID().uuidString)")!
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: FakeHistory(), link: link, dictation: FakeDictation(), wakeDefaults: defaults)
        #expect(chat.voiceSendDelay == 3)
        #expect(chat.voice?.sendDelay == .seconds(3))
        chat.setVoiceSendDelay(5)
        #expect(chat.voice?.sendDelay == .seconds(5))
        let again = ChatModel(joiID: "j1", joiName: "Joi", history: FakeHistory(), link: link, dictation: FakeDictation(), wakeDefaults: defaults)
        #expect(again.voiceSendDelay == 5)
        again.setVoiceSendDelay(99)
        #expect(again.voiceSendDelay == ChatModel.maxVoiceSendDelay)
    }

    private func model(history: FakeHistory = FakeHistory(), withSpeech: Bool = true) -> ChatModel {
        ChatModel(joiID: "j1", joiName: "Joi", history: history, link: link, speech: withSpeech ? speech : nil)
    }

    private func frame(_ ref: String?, _ data: NodeFrameData) -> NodeConnection.Event {
        .frame(NodeConnection.Incoming(ref: ref, data: data))
    }

    @Test func whatTheUserSaysAloudStopsHerAndGoesAsTypedWords() async throws {
        let dictation = FakeDictation()
        dictation.finalOnEnd = "good morning"
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: FakeHistory(), link: link, speech: speech, dictation: dictation, wakeDefaults: Self.sendAtOnce())
        await chat.start()
        let voice = try #require(chat.voice)
        voice.start()
        #expect(speech.stops == 1) // she was talking: talking over her stops her
        for _ in 0..<200 where voice.state != .listening { try await Task.sleep(for: .milliseconds(5)) }
        dictation.hear("good morning")
        voice.finish()
        for _ in 0..<200 where link.sentWords.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        #expect(link.sentWords == ["good morning"])
        #expect(chat.messages.map(\.role) == [.user, .joi])
        #expect(chat.messages[0].text == "good morning")
    }

    @Test func noRecognizerNoMicrophone() {
        #expect(model().voice == nil)
    }

    @Test func theWakeWordWaitsWhileSheTalks() async throws {
        let dictation = FakeDictation()
        let defaults = UserDefaults(suiteName: "joi.test.\(UUID().uuidString)")!
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: FakeHistory(), link: link, speech: speech, dictation: dictation, wakeDefaults: defaults)
        let wake = try #require(chat.wake)
        #expect(wake.phrase == "Hey Joi" && !wake.enabled && chat.voice?.state == .idle)
        wake.setEnabled(true)
        let voice = try #require(chat.voice)
        #expect(voice.state == .waiting)
        // her voice is not heard as the wake word
        chat.state(.talking)
        #expect(voice.state == .idle)
        chat.state(.idle)
        #expect(voice.state == .waiting)
        #expect(model().wake == nil)
    }

    @Test func theHistoryIsTheStartOfTheChat() async {
        let date = Date(timeIntervalSince1970: 1_800_000_000)
        let page = ChatHistory(messages: [
            ChatEntry(id: "m1", sentAt: date, type: "user", text: "Hi", reply: "Hello!"),
            ChatEntry(id: "m2", sentAt: date, type: "event", event: "node.first_boot", reply: "I'm awake."),
            ChatEntry(id: "m3", sentAt: date, type: "log", text: "Approved automatically: web_search"),
        ], more: true)
        let chat = model(history: FakeHistory(page: page))
        await chat.start()
        #expect(chat.messages.map(\.role) == [.user, .joi, .note, .joi, .note])
        #expect(chat.messages.map(\.text) == ["Hi", "Hello!", "She wakes up for the first time", "I'm awake.", "Approved automatically: web_search"])
        #expect(chat.hasMoreHistory)
        #expect(chat.status == .connected)
    }

    @Test func herAnswerIsWrittenAsItComesAndHerVoiceIsPlayed() async {
        let chat = model()
        await chat.start()
        await chat.send("  What's up?  ")
        #expect(link.sentWords == ["What's up?"])
        #expect(chat.messages.map(\.role) == [.user, .joi])
        #expect(chat.messages[1].streaming && chat.messages[1].turn == "t1")

        // her words wait for her voice: the chat does not run ahead of what she says
        chat.apply(frame("t1", .text(TextDelta(delta: "Not "))))
        chat.apply(frame("t1", .text(TextDelta(delta: "much."))))
        #expect(chat.messages[1].text == "")
        chat.apply(frame("t1", .reply(ChatReply(messageId: "m9", text: "Not much.", usage: Usage(promptTokens: 1, completionTokens: 1, firstTokenMs: 1, textMs: 1, speechMs: 1)))))
        chat.apply(frame("t1", .audio(AudioChunk(index: 0, text: "Not much.", mimeType: "audio/wav", data: Data([1, 2])))))
        #expect(chat.messages[1].text == "Not much.")
        chat.apply(frame("t1", .done(Done(messageId: "m9"))))
        #expect(!chat.messages[1].streaming)
        #expect(chat.messages[1].text == "Not much.")
        #expect(speech.chunks.map(\.index) == [0])
    }

    @Test func aTurnTheServerStartedIsShownToo() async {
        let chat = model()
        await chat.start()
        chat.apply(frame(nil, .turn(TurnStart(turn: "s7", cause: "first_boot"))))
        chat.apply(frame("s7", .text(TextDelta(delta: "I'm awake."))))
        // no voice came: her words are shown when the turn ends
        chat.apply(frame("s7", .done(Done(messageId: "m1"))))
        #expect(chat.messages.map(\.text) == ["I'm awake."])
        #expect(chat.messages[0].role == .joi && !chat.messages[0].streaming)
    }

    @Test func withoutSpeechHerWordsComeAsTheyAreWritten() async {
        let chat = model(withSpeech: false)
        await chat.start()
        chat.apply(frame(nil, .turn(TurnStart(turn: "s7", cause: "first_boot"))))
        chat.apply(frame("s7", .text(TextDelta(delta: "I'm awake."))))
        chat.apply(frame("s7", .done(Done(messageId: "m1"))))
        #expect(chat.messages.map(\.text) == ["I'm awake."])
        #expect(chat.messages[0].role == .joi && !chat.messages[0].streaming)
    }

    @Test func aTurnWithNoWordsLeavesNothingBehind() async {
        let chat = model()
        await chat.start()
        await chat.send("Hi")
        chat.apply(frame("t1", .done(Done(messageId: "m1"))))
        #expect(chat.messages.map(\.role) == [.user])
    }

    @Test func aFailedTurnIsAnError() async {
        let chat = model()
        await chat.start()
        await chat.send("Hi")
        chat.apply(frame("t1", .error(ApiError(code: "model_unavailable", message: "The model is down"))))
        #expect(chat.messages.map(\.role) == [.user, .error])
        #expect(chat.messages[1].text == "The model is down")
    }

    @Test func sayingWithoutAConnectionFailsAndIsNotKept() async {
        link.sayError = NodeConnectionError.notConnected
        let chat = model()
        await chat.start()
        await chat.send("Hi")
        #expect(chat.messages.map(\.role) == [.user, .error])
        #expect(chat.messages[1].text.hasPrefix("Not sent"))
    }

    /// A small picture on disk, as the camera or the library would hand it over.
    private func photo(width: Int = 40, height: Int = 20) throws -> URL {
        try TestImages.png(width: width, height: height)
    }

    @Test func anImageIsPreparedUploadedAndSentWithTheWords() async throws {
        let chat = model()
        chat.setCanSeeImages(true)
        await chat.start()
        let file = try photo()
        let sent = await chat.send("What is this?", images: [file])
        #expect(sent)
        // uploaded as a JPEG (the preparer's), and its id goes with the words
        #expect(link.sentWords == ["What is this?"])
        #expect(link.sentImageIDs == [["img-jpg"]])
        #expect(chat.messages[0].role == .user && chat.messages[0].imageCount == 1)
    }

    @Test func aMessageMayHaveOnlyAnImage() async throws {
        let chat = model()
        chat.setCanSeeImages(true)
        await chat.start()
        #expect(await chat.send("  ", images: [try photo()]))
        #expect(link.sentWords == [""])
    }

    @Test func anImageIsNotSentWhenSheCannotLookAtOne() async throws {
        let chat = model()
        await chat.start()
        #expect(await chat.send("Hi", images: [try photo()]) == false)
        #expect(link.sentWords.isEmpty)
        #expect(chat.messages.map(\.role) == [.error])
    }

    @Test func tooManyImagesAreNotSent() async throws {
        let chat = model()
        chat.setCanSeeImages(true)
        await chat.start()
        let files = try (0..<5).map { _ in try photo() }
        #expect(await chat.send("Hi", images: files) == false)
        #expect(link.sentWords.isEmpty)
    }

    @Test func wordsSaidAloudTakeTheImagesThatWait() async throws {
        let dictation = FakeDictation()
        dictation.finalOnEnd = "what is this"
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: FakeHistory(), link: link, speech: speech, dictation: dictation, wakeDefaults: Self.sendAtOnce())
        chat.setCanSeeImages(true)
        await chat.start()
        let file = try photo()
        #expect(chat.attach(file))
        let voice = try #require(chat.voice)
        voice.start()
        for _ in 0..<200 where voice.state != .listening { try await Task.sleep(for: .milliseconds(5)) }
        dictation.hear("what is this")
        voice.finish()
        for _ in 0..<200 where link.sentWords.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        #expect(link.sentWords == ["what is this"])
        #expect(link.sentImageIDs == [["img-jpg"]])
        #expect(chat.messages[0].role == .user && chat.messages[0].imageCount == 1)
        // nothing waits after, and the app's copy is gone
        #expect(chat.pendingImages.isEmpty)
        #expect(!FileManager.default.fileExists(atPath: file.path))
    }

    @Test func theImagesThatWaitGoWithTypedWordsOrAlone() async throws {
        let chat = model()
        chat.setCanSeeImages(true)
        await chat.start()
        chat.attach(try photo())
        chat.attach(try photo())
        #expect(await chat.sendWithPending("  "))
        #expect(link.sentWords == [""])
        #expect(link.sentImageIDs == [["img-jpg", "img-jpg"]])
        #expect(chat.pendingImages.isEmpty)
        // nothing to send: no words, no images
        #expect(await chat.sendWithPending(" ") == false)
        #expect(link.sentWords.count == 1)
    }

    @Test func atMostFourImagesWait() throws {
        let chat = model()
        for _ in 0..<ChatModel.maxImages { #expect(chat.attach(try photo())) }
        #expect(chat.attach(try photo()) == false)
        #expect(chat.pendingImages.count == ChatModel.maxImages)
    }

    @Test func theImagesWaitAgainWhenTheMessageWasNotSent() async throws {
        let chat = model(history: FakeHistory(uploadError: ServerError(status: 400, code: "bad_image", message: "Not an image")))
        chat.setCanSeeImages(true)
        await chat.start()
        let file = try photo()
        chat.attach(file)
        #expect(await chat.sendWithPending("Hi") == false)
        #expect(chat.pendingImages == [file])
        #expect(FileManager.default.fileExists(atPath: file.path))
    }

    @Test func anImageTheServerRefusesIsNotSentAndTheReasonIsShown() async throws {
        let chat = model(history: FakeHistory(uploadError: ServerError(status: 400, code: "bad_image", message: "Not an image")))
        chat.setCanSeeImages(true)
        await chat.start()
        #expect(await chat.send("Hi", images: [try photo()]) == false)
        #expect(link.sentWords.isEmpty)
        #expect(chat.messages.map(\.role) == [.error])
        #expect(chat.messages[0].text == "Not sent: Not an image")
    }

    @Test func theHistoryShowsHowManyImagesWentWithWords() {
        let entry = ChatEntry(id: "e1", sentAt: Date(), type: "user", text: "", images: ["a", "b"])
        let messages = ChatModel.messages(of: [entry])
        #expect(messages.count == 1 && messages[0].imageCount == 2)
    }

    @Test func aLineFollowsTheLastSummarizedMessageAndHerRepliesCountTheirPictures() {
        let entries = [
            ChatEntry(id: "e1", sentAt: Date(), type: "user", text: "Look", reply: "A recipe.", toolImages: ["p1", "p2"], summarized: true),
            ChatEntry(id: "e2", sentAt: Date(), type: "user", text: "More", reply: "Soup.", summarized: true),
            ChatEntry(id: "e3", sentAt: Date(), type: "user", text: "Now?", reply: "Still soup."),
        ]
        let messages = ChatModel.messages(of: entries)
        #expect(messages.map(\.role) == [.user, .joi, .user, .joi, .summaryBreak, .user, .joi])
        #expect(messages[1].toolImageCount == 2)
        #expect(messages[3].toolImageCount == 0)
        // nothing summarized: no line
        #expect(!ChatModel.messages(of: [entries[2]]).contains { $0.role == .summaryBreak })
        #expect(ChatModel.historyWindow == 500)
    }

    @Test func emptyWordsAreNotSent() async {
        let chat = model()
        await chat.start()
        await chat.send("   \n")
        #expect(chat.messages.isEmpty && link.sentWords.isEmpty)
    }

    @Test func aLostConnectionEndsTheTurnAndComesBack() async {
        let chat = model()
        await chat.start()
        await chat.send("Hi")
        chat.apply(.disconnected(code: 1006, reason: "lost"))
        chat.apply(.retrying(seconds: 2))
        #expect(chat.status == .reconnecting(seconds: 2))
        #expect(chat.messages.map(\.role) == [.user, .note]) // her empty message is gone, and the user is told
        chat.apply(.connecting)
        #expect(chat.status == .connecting)
        chat.apply(.reconnected(Welcome(protocol: "1.8", server: "s", version: "v", session: "s2", joi: JoiSummary(id: "j1", name: "Joi"), heartbeatSeconds: 30)))
        #expect(chat.status == .connected)
    }

    @Test func aReplyCutOffByALostConnectionIsFetchedWhenItIsBack() async throws {
        // her voice holds her words back until it plays: without speech they show as they come
        let date = Date()
        let before = ChatHistory(messages: [ChatEntry(id: "m1", sentAt: date, type: "user", text: "Hi", reply: "Hello!")], more: false)
        let history = ChangingHistory([before, before,
            ChatHistory(messages: [ChatEntry(id: "m1", sentAt: date, type: "user", text: "Hi", reply: "Hello!"),
                                   ChatEntry(id: "m2", sentAt: date, type: "user", text: "Explain", reply: "The whole long answer.")], more: false)])
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: history, link: link)
        chat.catchUpDelays = [.zero, .milliseconds(20), .milliseconds(20)]
        await chat.start()
        await chat.send("Explain")
        chat.apply(frame("t1", .text(TextDelta(delta: "The whole"))))
        chat.apply(.disconnected(code: 1006, reason: "lost"))
        #expect(chat.messages.last?.role == .note)
        chat.apply(.reconnected(Welcome(protocol: "1.8", server: "s", version: "v", session: "s2", joi: JoiSummary(id: "j1", name: "Joi"), heartbeatSeconds: 30)))
        // the server was still finishing the turn at the first try: the second has her stored reply
        for _ in 0..<100 where chat.messages.last?.text != "The whole long answer." { try await Task.sleep(for: .milliseconds(10)) }
        #expect(chat.messages.map(\.text) == ["Hi", "Hello!", "Explain", "The whole long answer."])
        #expect(history.calls == 3)
    }

    @Test func aReconnectWithNoTurnCutOffReadsNothing() async {
        let history = ChangingHistory([ChatHistory(messages: [], more: false)])
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: history, link: link, speech: speech)
        await chat.start()
        chat.apply(.disconnected(code: 1006, reason: "lost"))
        chat.apply(.reconnected(Welcome(protocol: "1.8", server: "s", version: "v", session: "s2", joi: JoiSummary(id: "j1", name: "Joi"), heartbeatSeconds: 30)))
        try? await Task.sleep(for: .milliseconds(50))
        #expect(history.calls == 1)
    }

    @Test func aConnectionThatEndedForGoodIsOffline() async {
        let chat = model()
        await chat.start()
        chat.apply(.closed(code: 4009, reason: "revoked"))
        #expect(chat.status == .offline("revoked"))
    }

    @Test func aFailedConnectIsOfflineAndCanBeTriedAgain() async {
        link.connectError = ChannelClosed(code: 1006, reason: "no network")
        let chat = model()
        await chat.start()
        #expect(chat.status == .offline("no network"))
        link.connectError = nil
        await chat.start()
        #expect(chat.status == .connected)
    }

    @Test func aHistoryThatFailsIsToldAndTheChatGoesOn() async {
        let chat = model(history: FakeHistory(error: ServerError(status: 500, code: "x", message: "broken")))
        await chat.start()
        #expect(chat.messages.map(\.role) == [.error])
        #expect(chat.status == .connected)
    }

    @Test func eventsComeThroughTheStreamToo() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        link.tell(frame(nil, .turn(TurnStart(turn: "s1", cause: "x"))))
        link.tell(frame("s1", .text(TextDelta(delta: "Hello"))))
        for _ in 0..<200 where chat.messages.first?.text != "Hello" { try await Task.sleep(for: .milliseconds(5)) }
        #expect(chat.messages.first?.text == "Hello")
        await chat.stop()
        #expect(link.closed)
    }

    @Test func herBodyFollowsHerTurnsAndTheConnection() async {
        let player = FakePlayer()
        let roles = JoiAnimations(sleeping: "sleep", wakingUp: "wake", idle: ["idle"], talking: ["talk"])
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: FakeHistory(), link: link, speech: nil, player: player, roles: roles)
        await chat.start()
        #expect(player.played == ["idle loop"])
        // her first waking up: she sleeps while her words are written, they are shown when she is awake
        chat.apply(frame(nil, .turn(TurnStart(turn: "s1", cause: "first_boot"))))
        chat.apply(frame("s1", .text(TextDelta(delta: "I'm awake."))))
        chat.apply(frame("s1", .done(Done(messageId: "m1"))))
        #expect(player.played == ["idle loop", "sleep loop", "wake"])
        #expect(chat.messages.map(\.text) == [""])
        #expect(chat.avatarState == .wakingUp)
        // her eyes: open while she is idle, shut while she sleeps, opening as she wakes up
        #expect(player.eyes == ["auto 0.25", "closed 0.4", "auto 1.5"])
        player.onEnded?()
        #expect(chat.messages.map(\.text) == ["I'm awake."])
        #expect(chat.avatarState == .idle)
        // her mood, as the server says it, goes to her body
        chat.apply(frame(nil, .mood(MoodState(mood: "happy", name: "Happy", expression: "happy", weight: 0.7))))
        #expect(player.moods == [MoodState(mood: "happy", name: "Happy", expression: "happy", weight: 0.7)])
        // a gesture she chose
        chat.apply(frame(nil, .animation(PlayAnimation(animation: "wave"))))
        #expect(player.played.last == "wave")
        player.onEnded?()
        // her stance, when her body has it: it loops in place of idle; none ends it
        player.animations = ["idle", "dance"]
        chat.apply(frame(nil, .stance(StanceState(animation: "sit", name: "Sit"))))
        #expect(player.played.last == "idle loop")
        #expect(chat.heldStance == "sit")
        chat.apply(frame(nil, .stance(StanceState(animation: "dance", name: "Dance"))))
        #expect(player.played.last == "dance loop")
        chat.apply(frame(nil, .stance(StanceState())))
        #expect(player.played.last == "idle loop")
        player.animations = nil
        // the server is gone: she is frozen
        chat.apply(.disconnected(code: 1006, reason: "lost"))
        chat.apply(.retrying(seconds: 1))
        #expect(player.offline)
        chat.apply(.reconnected(Welcome(protocol: "1.8", server: "s", version: "v", session: "s2", joi: JoiSummary(id: "j1", name: "Joi"), heartbeatSeconds: 30)))
        #expect(!player.offline)
    }

    /// Starts a change and waits until its frame is out; returns the answer's task and the frame's id.
    private func startSwitch(_ chat: ChatModel) async throws -> (Task<ChatModel.PartAnswer, Never>, String) {
        let answer = Task { await chat.switchPart("mesh:Hat", to: "off") }
        for _ in 0..<200 where link.sentFrames.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        let frame = try #require(link.sentFrames.last)
        #expect(frame.type == "part")
        return (answer, try #require(frame.id))
    }

    @Test func aPartIsPutInAnotherStateAndTheServersAnswerSaysItWasKept() async throws {
        var kept = 0
        let chat = model(withSpeech: false)
        chat.onPartKept = { kept += 1 }
        await chat.start()
        let (answer, id) = try await startSwitch(chat)
        #expect(chat.switchingPart == "mesh:Hat")
        // only one at a time
        #expect(await chat.switchPart("mesh:Shoes", to: "off") == .failed("Another change is on its way."))
        chat.apply(frame(id, .partKept(PartKept(part: "mesh:Hat", state: "off", told: true))))
        #expect(await answer.value == .kept(told: true))
        #expect(chat.switchingPart == nil && kept == 1)
        #expect(chat.messages.isEmpty)
    }

    @Test func privacyModeIsSwitchedThroughTheServerAndShownAsItSays() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        #expect(!chat.privacyOn)
        await chat.setPrivacy(true)
        let sent = try #require(link.sentFrames.last)
        #expect(sent.type == "privacy")
        // nothing changes until the server says so
        #expect(!chat.privacyOn)
        chat.apply(frame(nil, .privacy(PrivacyState(on: true, since: Date()))))
        #expect(chat.privacyOn)
        // refused (no private model): the user is told, the mode stays as the server said
        await chat.setPrivacy(false)
        let id = try #require(link.sentFrames.last?.id)
        chat.apply(frame(id, .error(ApiError(code: "conflict", message: "No private model"))))
        #expect(chat.privacyOn)
        #expect(chat.messages.last?.text == "No private model")
        chat.apply(frame(nil, .privacy(PrivacyState(on: false))))
        #expect(!chat.privacyOn)
    }

    @Test func sheIsStoppedAndAskedToGreetTheUser() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        #expect(!chat.canStop)
        chat.apply(frame(nil, .turn(TurnStart(turn: "s-1", cause: "connected"))))
        #expect(chat.canStop)
        await chat.stopHer()
        #expect(link.sentFrames.last?.type == "stop")
        chat.apply(frame("s-1", .error(ApiError(code: "stopped", message: "The turn was stopped"))))
        #expect(!chat.canStop)
        #expect(chat.messages.last?.role == .note && chat.messages.last?.text == "Stopped")
        await chat.greetMe()
        #expect(link.sentFrames.last?.type == "greet")
    }

    @Test func aTurnThatWentOnWithoutThePhoneIsReadWhenTheServerSaysItIsStored() async throws {
        let date = Date()
        let greeting = ChatEntry(id: "m2", sentAt: date, type: "event", event: "node.connected", reply: "Welcome back!")
        let history = ChangingHistory([ChatHistory(messages: [], more: false), ChatHistory(messages: [greeting], more: false)])
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: history, link: link)
        await chat.start()
        chat.apply(frame(nil, .event(ServerEvent(name: "history", at: date))))
        for _ in 0..<100 where chat.messages.last?.text != "Welcome back!" { try await Task.sleep(for: .milliseconds(10)) }
        #expect(chat.messages.map(\.text) == ["Connected", "Welcome back!"])
    }

    @Test func herRefusalIsTheAnswer() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        let (answer, id) = try await startSwitch(chat)
        chat.apply(frame(id, .partRefused(PartRefused(part: "mesh:Hat", state: "off", reason: "Not in front of you."))))
        #expect(await answer.value == .refused("Not in front of you."))
    }

    @Test func anErrorOfThePartIsNotATurnsError() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        let (answer, id) = try await startSwitch(chat)
        chat.apply(frame(id, .error(ApiError(code: "bad_message", message: "No such state"))))
        #expect(await answer.value == .failed("No such state"))
        #expect(chat.messages.isEmpty)
    }

    @Test func aLostConnectionEndsAChangeOfAPart() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        let (answer, _) = try await startSwitch(chat)
        chat.apply(.disconnected(code: 1006, reason: "lost"))
        #expect(await answer.value == .failed("The connection was lost."))
    }

    @Test func anOutfitIsPutOnAndTheBodyEventSaysItWas() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        let put = Task { await chat.wearOutfit("o2") }
        for _ in 0..<200 where link.sentFrames.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        let sent = try #require(link.sentFrames.last)
        #expect(sent.type == "outfit")
        #expect(sent.data?["outfit"] == .string("o2"))
        await put.value
        #expect(chat.wearingOutfit == "o2")
        // one at a time
        await chat.wearOutfit("o1")
        #expect(link.sentFrames.count == 1)
        chat.apply(frame(nil, .event(ServerEvent(name: "body", at: Date()))))
        #expect(chat.wearingOutfit == nil && chat.outfitFailure == nil)
    }

    @Test func anErrorOfTheOutfitIsItsFailureAndALostConnectionEndsIt() async throws {
        let chat = model(withSpeech: false)
        await chat.start()
        await chat.wearOutfit("nope")
        let id = try #require(link.sentFrames.last?.id)
        chat.apply(frame(id, .error(ApiError(code: "bad_message", message: "Her body has no outfit nope"))))
        #expect(chat.wearingOutfit == nil && chat.outfitFailure == "Her body has no outfit nope")
        #expect(chat.messages.isEmpty)
        await chat.wearOutfit("o1")
        #expect(chat.wearingOutfit == "o1" && chat.outfitFailure == nil)
        chat.apply(.disconnected(code: 1006, reason: "lost"))
        #expect(chat.wearingOutfit == nil && chat.outfitFailure == "The connection was lost.")
    }

    @Test func eventsHaveLinesForTheUser() {
        #expect(ChatModel.eventNote("node.connected") == "Connected")
        #expect(ChatModel.eventNote("node.some_new_cause") == "Some new cause")
    }

    @Test func aServerEventIsToldToTheApp() async {
        let chat = model(withSpeech: false)
        var names: [String] = []
        chat.onServerEvent = { names.append($0) }
        chat.apply(frame(nil, .event(ServerEvent(name: "body", at: Date()))))
        #expect(names == ["body"])
    }

    @Test func aPairingLinkHasTheServerAndTheOffer() {
        let link = URL(string: "joi://pair?server=http%3A%2F%2F192.168.1.5%3A8080&offer=aB-_9")!
        let pairing = AppModel.pairing(from: link)
        #expect(pairing?.server.absoluteString == "http://192.168.1.5:8080" && pairing?.offer == "aB-_9")
        #expect(AppModel.pairing(from: URL(string: "https://pair?server=x&offer=y")!) == nil) // not of the app
        #expect(AppModel.pairing(from: URL(string: "joi://other?server=x&offer=y")!) == nil)
        #expect(AppModel.pairing(from: URL(string: "joi://pair?server=joi.example.com")!) == nil) // no offer
        #expect(AppModel.pairing(from: URL(string: "joi://pair?server=joi.example.com&offer=a%20b")!) == nil) // not a secret of the server
        #expect(AppModel.pairing(from: URL(string: "joi://pair?server=ftp%3A%2F%2Fx&offer=y")!) == nil)
    }

    @Test func anAddressIsMadeIntoAnUrl() {
        #expect(AppModel.url("joi.example.com")?.absoluteString == "https://joi.example.com")
        #expect(AppModel.url(" http://192.168.1.5:8080 ")?.absoluteString == "http://192.168.1.5:8080")
        #expect(AppModel.url("ftp://x") == nil)
        #expect(AppModel.url("  ") == nil)
    }
}

/// A history that changes between calls: the pages in turn, the last one again after.
final class ChangingHistory: HistorySource, @unchecked Sendable {
    private let lock = NSLock()
    private var pages: [ChatHistory]
    private var count = 0
    var calls: Int { lock.withLock { count } }

    init(_ pages: [ChatHistory]) { self.pages = pages }

    func history(_ joi: String, limit: Int, before: String?) async throws -> ChatHistory {
        lock.withLock {
            count += 1
            return pages.count > 1 ? pages.removeFirst() : pages[0]
        }
    }

    func uploadImage(_ joi: String, file: URL) async throws -> ImageUpload { throw CancellationError() }
    func approveTask(_ joi: String, _ task: String, always: Bool) async throws -> TaskInfo { throw CancellationError() }
    func denyTask(_ joi: String, _ task: String, reason: String?) async throws -> TaskInfo { throw CancellationError() }
}

/// A source of tasks that records the answers.
final class FakeTasks: HistorySource, @unchecked Sendable {
    private let lock = NSLock()
    private var answers: [String] = []
    var error: Error?
    var recorded: [String] { lock.withLock { answers } }

    func history(_ joi: String, limit: Int, before: String?) async throws -> ChatHistory { ChatHistory(messages: [], more: false) }

    func approveTask(_ joi: String, _ task: String, always: Bool) async throws -> TaskInfo {
        if let error { throw error }
        lock.withLock { answers.append("approve \(task)\(always ? " always" : "")") }
        return Self.task(task, "running")
    }

    func denyTask(_ joi: String, _ task: String, reason: String?) async throws -> TaskInfo {
        if let error { throw error }
        lock.withLock { answers.append("deny \(task)") }
        return Self.task(task, "cancelled")
    }

    static func task(_ id: String, _ status: String) -> TaskInfo {
        TaskInfo(id: id, title: "Search the web", tool: "web_search", toolDescription: "Searches the web", status: status,
                 question: "weather in Brno", url: nil, result: nil, error: nil, created: Date(), started: nil, finished: nil, steps: nil)
    }
}

@MainActor @Suite struct TaskQuestionTests {
    let link = FakeLink()

    private func model(_ tasks: FakeTasks = FakeTasks()) -> ChatModel {
        ChatModel(joiID: "j1", joiName: "Joi", history: tasks, link: link)
    }

    private func task(_ id: String, _ status: String = "waiting") -> NodeConnection.Event {
        .frame(NodeConnection.Incoming(ref: nil, data: .task(FakeTasks.task(id, status))))
    }

    @Test func aTaskThatWaitsIsAskedOnceAndTakenBackWhenItIsAnswered() {
        let chat = model()
        chat.apply(task("a"))
        chat.apply(task("b"))
        chat.apply(task("a"))
        #expect(chat.questions.map(\.id) == ["a", "b"])
        // answered somewhere else
        chat.apply(task("a", "running"))
        #expect(chat.questions.map(\.id) == ["b"])
        // a task that does not wait is no question
        chat.apply(task("c", "running"))
        #expect(chat.questions.map(\.id) == ["b"])
    }

    @Test func approvingAndDenyingAreSentAndTakeTheQuestionBack() async {
        let tasks = FakeTasks()
        let chat = model(tasks)
        chat.apply(task("a"))
        chat.apply(task("b"))
        chat.apply(task("c"))
        await chat.answer(chat.questions[0], .approve)
        await chat.answer(chat.questions[0], .deny)
        await chat.answer(chat.questions[0], .approveAlways)
        #expect(tasks.recorded == ["approve a", "deny b", "approve c always"])
        #expect(chat.questions.isEmpty)
        #expect(chat.questionNote == nil)
    }

    @Test func aTaskAnsweredElsewhereIsAConflictAndSimplyGoes() async {
        let tasks = FakeTasks()
        tasks.error = ServerError(status: 409, code: "conflict", message: "Answered already")
        let chat = model(tasks)
        chat.apply(task("a"))
        await chat.answer(chat.questions[0], .approve)
        #expect(chat.questions.isEmpty)
        #expect(chat.questionNote == nil)
    }

    @Test func aFailedAnswerKeepsTheQuestionAndSaysWhy() async {
        let tasks = FakeTasks()
        tasks.error = ServerError(status: 500, code: "internal", message: "Broken")
        let chat = model(tasks)
        chat.apply(task("a"))
        await chat.answer(chat.questions[0], .approve)
        #expect(chat.questions.map(\.id) == ["a"])
        #expect(chat.questionNote != nil)
        #expect(chat.answering == nil)
    }

    @Test func aLostConnectionForgetsTheQuestions() {
        let chat = model()
        chat.apply(task("a"))
        chat.apply(.retrying(seconds: 1))
        #expect(chat.questions.isEmpty)
    }
}

/// A source whose offered files are written into the folder asked for.
struct FakeFiles: HistorySource {
    func history(_ joi: String, limit: Int, before: String?) async throws -> ChatHistory { ChatHistory(messages: [], more: false) }

    func offeredFile(_ offer: FileOffer, into folder: URL) async throws -> URL {
        if offer.offer == "gone" { throw ServerError(status: 404, code: "not_found", message: "No such offer") }
        let dir = folder.appendingPathComponent(offer.offer)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let file = dir.appendingPathComponent(JoiClient.safeName(offer.name))
        try Data("pdf".utf8).write(to: file)
        return file
    }
}

@MainActor @Suite struct FileOfferTests {
    private func call(_ offer: String, path: String = "/api/v1/jois/j1/offers/abc") -> ToolCall {
        ToolCall(callId: "c1", tool: "offer_file", arguments: ["offer": .string(offer), "name": .string("../study.pdf"), "size": .int(2_500_000),
                                                                "mimeType": .string("application/pdf"), "path": .string(path),
                                                                "expiresAt": .string("2026-12-11T10:00:00Z"), "note": .string("The study")],
                 timeoutSeconds: 60)
    }

    @Test func anOfferIsShownAnsweredAtOnceDownloadedOnlyWhenAskedAndGoesWhenDismissed() async throws {
        let chat = ChatModel(joiID: "j1", joiName: "Joi", history: FakeFiles(), link: FakeLink())
        let result = chat.handleTool(call("abc"))
        #expect(result.ok)
        #expect(result.content.contains("_study.pdf"))
        #expect(chat.fileOffers.map(\.note) == ["The study"])
        #expect(chat.downloadedOffers.isEmpty)
        // the same offer again is shown once; another address is refused, and other tools are not here
        _ = chat.handleTool(call("abc"))
        #expect(chat.fileOffers.count == 1)
        #expect(chat.handleTool(call("x", path: "https://elsewhere.example/x")).error == "bad_arguments")
        #expect(chat.handleTool(ToolCall(callId: "c2", tool: "reboot", arguments: [:], timeoutSeconds: 60)).error == "unknown_tool")

        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("offers-test-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: folder) }
        let offer = try #require(chat.fileOffers.first)
        await chat.download(offer, into: folder)
        let file = try #require(chat.downloadedOffers["abc"])
        #expect(file.lastPathComponent == "_study.pdf")
        chat.dismiss(offer)
        #expect(chat.fileOffers.isEmpty)
        #expect(!FileManager.default.fileExists(atPath: file.path))

        _ = chat.handleTool(call("gone"))
        await chat.download(try #require(chat.fileOffers.first), into: folder)
        #expect(chat.offerNote?.contains("No such offer") == true)
    }
}
