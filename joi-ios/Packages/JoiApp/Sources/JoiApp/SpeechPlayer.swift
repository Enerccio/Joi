import AVFoundation
import Foundation
import JoiProtocol

/// Plays the pieces of her speech one after the other as they come (the server renders the next while one plays).
@MainActor public final class SpeechPlayer: NSObject, SpeechPlaying, AVAudioPlayerDelegate {
    private var queue: [(number: Int, chunk: AudioChunk)] = []
    private var player: AVAudioPlayer?
    private var numbers = 0
    /// The release of the audio after her last piece, held back a moment: the next sentence often comes right after, and the music should
    /// not swell between them.
    private var release: Task<Void, Never>?
    private let releaseDelay: Duration
    public var onFinished: (@MainActor () -> Void)?
    /// A piece came, before it plays: the number it plays under and the piece (her mouth is read from its sound).
    public var onQueued: (@MainActor (Int, AudioChunk) -> Void)?
    /// The piece of that number plays now.
    public var onStarted: (@MainActor (Int) -> Void)?
    /// Nothing plays any more: her speech is over, or was stopped.
    public var onStopped: (@MainActor () -> Void)?

    public init(releaseDelay: Duration = .milliseconds(1500)) {
        self.releaseDelay = releaseDelay
        super.init()
    }

    public func enqueue(_ chunk: AudioChunk) {
        numbers += 1
        queue.append((numbers, chunk))
        onQueued?(numbers, chunk)
        if player == nil { playNext() }
    }

    /// Barge-in: what she was saying is dropped.
    public func stop() {
        queue = []
        player?.stop()
        if player != nil { releaseAudio() }
        player = nil
        onStopped?()
    }

    /// The phone's audio while she speaks, as a navigation app has it: other apps' music goes quieter (`duckOthers`), a podcast or an audiobook
    /// pauses (`interruptSpokenAudioAndMixWithOthers`); both come back when she is done (`releaseAudio`). Without these options `.playback`
    /// stops the other app, and without the release it is never told it may go on.
    private func takeAudio() {
        release?.cancel()
        release = nil
        // set for every piece, even while it is still held: between two pieces the microphone may have taken the session (the wake word sets
        // playAndRecord), and a piece played in that category is quiet and does not duck the other apps
        #if os(iOS)
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio,
                                                        options: [.duckOthers, .interruptSpokenAudioAndMixWithOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        #endif
    }

    /// She is done: the other apps get their volume back, and a paused one is told it may resume. Before `onFinished` / `onStopped`, which
    /// may open the microphone again (the wake word takes the session with its own category); it fails harmlessly while that runs. Held
    /// back by `releaseDelay`, and dropped when another piece comes first.
    private func releaseAudio() {
        release?.cancel()
        let delay = releaseDelay
        release = Task { @MainActor [weak self] in
            try? await Task.sleep(for: delay)
            guard let self, !Task.isCancelled, self.player == nil else { return }
            self.release = nil
            #if os(iOS)
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            #endif
        }
    }

    private func playNext() {
        guard !queue.isEmpty else {
            let wasPlaying = player != nil
            player = nil
            if wasPlaying {
                releaseAudio()
                onStopped?()
                onFinished?()
            }
            return
        }
        let (number, chunk) = queue.removeFirst()
        takeAudio()
        do {
            let next = try AVAudioPlayer(data: chunk.data)
            next.delegate = self
            next.play()
            player = next
            onStarted?(number)
        } catch {
            playNext() // a piece that cannot be played is skipped
        }
    }

    /// Called on a thread of AVFoundation's.
    public nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        Task { @MainActor in self.playNext() }
    }
}
