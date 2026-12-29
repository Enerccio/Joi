package io.github.enerccio.joi.app

import io.github.enerccio.joi.app.BodyFixtures.Obj
import io.github.enerccio.joi.app.body.AvatarModel
import io.github.enerccio.joi.app.body.BodyFiles
import io.github.enerccio.joi.app.body.BodySource
import io.github.enerccio.joi.app.body.RendererBridge
import io.github.enerccio.joi.client.ServerError
import io.github.enerccio.joi.client.body.JoiaAnimation
import io.github.enerccio.joi.client.body.JoiaStep
import io.github.enerccio.joi.protocol.AudioChunk
import io.github.enerccio.joi.protocol.BodyAnimations
import io.github.enerccio.joi.protocol.BodyInfo
import io.github.enerccio.joi.protocol.BodyModel
import io.github.enerccio.joi.protocol.BodyOutfit
import io.github.enerccio.joi.protocol.BodyPart
import io.github.enerccio.joi.protocol.BodyColor
import io.github.enerccio.joi.protocol.BodyToggle
import io.github.enerccio.joi.protocol.Download
import io.github.enerccio.joi.protocol.MoodState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File
import java.time.Instant
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the bridge sent to the page. */
class Sent {
    val messages = mutableListOf<JsonObject>()
    fun types() = messages.map { it["type"]!!.jsonPrimitive.content }
}

class BodyFilesTest {
    @Test fun herFilesAreUnpackedOnceAndTheClipsAreFoundByTheirUuid() {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val joim = File(folder, "abc.joim").apply { writeBytes(BodyFixtures.joim(byteArrayOf(7, 8, 9))) }
            val animations = listOf(Obj("uuid" to "wave", "steps" to listOf(Obj("clip" to "c1"), Obj("clip" to "c2"))))
            val joia = File(folder, "def.joia").apply {
                writeBytes(BodyFixtures.joia(listOf("c1" to "c1".encodeToByteArray(), "c2" to "c2".encodeToByteArray()), animations))
            }
            val cache = File(folder, "cache")
            val files = BodyFiles.unpack(joim, joia, cache)
            assertContentEquals(byteArrayOf(7, 8, 9), files.model!!.readBytes())
            assertEquals(listOf("c1", "c2"), files.animations["wave"]?.steps?.map { it.clip })
            assertEquals("c2", files.clips["c2"]!!.readText())
            assertEquals(1.5, files.lengths["c1"])
            // the second time nothing is unpacked again, and it is the same
            joim.delete()
            joia.delete()
            joim.writeBytes(ByteArray(0)) // not read again: a broken file would fail
            val again = BodyFiles.unpack(joim, null, cache)
            assertEquals(files.model, again.model)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun noFilesIsNoBody() {
        val files = BodyFiles.unpack(null, null, BodyFixtures.temporaryFolder())
        assertTrue(files.model == null && files.animations.isEmpty())
    }

    @Test fun theFilesOfOtherBodiesAreCleanedAway() {
        val folder = BodyFixtures.temporaryFolder()
        try {
            for (name in listOf("a.joim", "a-joim", "b.joim", "b-joim", "other.txt")) File(folder, name).createNewFile()
            BodyFiles.clean(folder, setOf("a.joim", "a-joim"))
            assertEquals(setOf("a.joim", "a-joim", "other.txt"), folder.list()!!.toSet())
        } finally {
            folder.deleteRecursively()
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RendererBridgeTest {
    private fun TestScope.bridge(animations: List<JoiaAnimation> = emptyList(), lengths: Map<String, Double> = emptyMap()): Pair<RendererBridge, Sent> {
        val bridge = RendererBridge(backgroundScope)
        val sent = Sent()
        bridge.send = { sent.messages += it }
        bridge.show(BodyFiles(File("/m.vrm"), animations.associateBy { it.uuid }, mapOf("c1" to File("/c1.vrma")), lengths))
        sent.messages.clear()
        return bridge to sent
    }

    private fun JsonElement.obj() = jsonObject

    @Test fun aLoopingAnimationIsSentAsMade() = runTest {
        val wave = JoiaAnimation(
            uuid = "wave", name = "Wave",
            steps = listOf(JoiaStep(clip = "c1", loop = true, speed = 2.0, inPlace = true, rotation = listOf(0.0, 1.0, 0.0, 0.0), translation = listOf(0.0, 0.5, 0.0), blend = 0.5)),
        )
        val (bridge, sent) = bridge(listOf(wave))
        bridge.play("wave", loop = true)
        val message = sent.messages[0]
        assertEquals("play", message["type"]!!.jsonPrimitive.content)
        assertEquals(JsonArray(listOf(JsonPrimitive("body/clip/c1.vrma"))), message["clips"])
        val sequence = message["sequence"]!!.obj()
        assertEquals(JsonPrimitive(true), sequence["loop"])
        val step = sequence["steps"]!!.jsonArray[0].obj()
        assertEquals(JsonPrimitive(0), step["src"])
        assertEquals(JsonPrimitive(true), step["loop"])
        assertEquals(JsonPrimitive(2.0), step["speed"])
        assertEquals(JsonPrimitive(true), step["inPlace"])
        assertEquals(JsonArray(listOf(0.0, 1.0, 0.0, 0.0).map { JsonPrimitive(it) }), step["rotation"])
        assertEquals(JsonArray(listOf(0.0, 0.5, 0.0).map { JsonPrimitive(it) }), step["translation"])
        assertEquals(JsonPrimitive(0.5), step["blend"])
    }

    @Test fun herVoiceIsSentForHerMouthAndNotKept() = runTest {
        val (bridge, sent) = bridge()
        bridge.speech(2, AudioChunk(0, "Hi", "audio/wav", byteArrayOf(1, 2, 3)))
        bridge.speechStarted(2)
        bridge.speechStopped()
        assertEquals(listOf("speech", "speech-start", "speech-stop"), sent.types())
        assertEquals(JsonPrimitive("AQID"), sent.messages[0]["data"])
        assertEquals(JsonPrimitive(2), sent.messages[0]["index"])
        sent.messages.clear()
        bridge.pageReady()
        assertFalse(sent.types().any { it.startsWith("speech") })
    }

    @Test fun herEyesAndMoodAreSentAndSentAgainToANewPage() = runTest {
        val (bridge, sent) = bridge()
        bridge.setEyes("closed", 3.0)
        bridge.setMood(MoodState(mood = "sleepy", name = "Sleepy", expression = "relaxed", weight = 0.3, eyes = "half"))
        bridge.setMood(null)
        assertEquals(listOf("eyes", "mood", "mood"), sent.types())
        assertEquals(JsonPrimitive("closed"), sent.messages[0]["eyes"])
        assertEquals(JsonPrimitive(3.0), sent.messages[0]["ease"])
        val mood = sent.messages[1]
        assertEquals(JsonPrimitive("sleepy"), mood["mood"])
        assertEquals(JsonPrimitive("relaxed"), mood["expression"])
        assertEquals(JsonPrimitive(0.3), mood["weight"])
        assertEquals(JsonPrimitive("half"), mood["eyes"])
        assertNull(sent.messages[2]["mood"])
        sent.messages.clear()
        bridge.pageReady()
        val again = sent.messages.filter { it["type"]!!.jsonPrimitive.content in setOf("eyes", "mood") }
        assertTrue(again.size == 2 && again[1]["mood"] == null)
    }

    @Test fun anAnimationsFaceGoesWithItsSequence() = runTest {
        val sleeping = JoiaAnimation(uuid = "sleep", steps = listOf(JoiaStep(clip = "c1")), eyes = "closed", expression = "sad")
        val plain = JoiaAnimation(uuid = "plain", steps = listOf(JoiaStep(clip = "c1")))
        val (bridge, sent) = bridge(listOf(sleeping, plain))
        bridge.play("sleep", loop = true)
        bridge.play("plain", loop = true)
        assertEquals(JsonObject(mapOf("eyes" to JsonPrimitive("closed"), "expression" to JsonPrimitive("sad"))), sent.messages[0]["sequence"]!!.obj()["face"])
        assertNull(sent.messages[1]["sequence"]!!.obj()["face"])
    }

    @Test fun aClipPlayedByTwoStepsIsSentOnce() = runTest {
        val wave = JoiaAnimation(uuid = "wave", steps = listOf(JoiaStep(clip = "c1"), JoiaStep(clip = "c2"), JoiaStep(clip = "c1")))
        val (bridge, sent) = bridge(listOf(wave))
        bridge.play("wave", loop = false)
        val message = sent.messages[0]
        assertEquals(JsonArray(listOf(JsonPrimitive("body/clip/c1.vrma"), JsonPrimitive("body/clip/c2.vrma"))), message["clips"])
        val steps = message["sequence"]!!.obj()["steps"]!!.jsonArray.map { it.obj() }
        assertEquals(listOf(JsonPrimitive(0), JsonPrimitive(1), JsonPrimitive(0)), steps.map { it["src"] })
        // once: no step loops
        assertTrue(steps.all { it["loop"] == JsonPrimitive(false) })
    }

    @Test fun theEndOfAnAnimationThatDoesNotLoopIsToldOnce() = runTest {
        val (bridge, _) = bridge(listOf(JoiaAnimation(uuid = "wave", steps = listOf(JoiaStep(clip = "c1")))))
        var ended = 0
        bridge.onEnded = { ended += 1 }
        bridge.play("wave", loop = false)
        bridge.ended(1)
        bridge.ended(1)
        assertEquals(1, ended)
        // one that was replaced is not told
        bridge.play("wave", loop = false)
        bridge.play("wave", loop = true)
        bridge.ended(2)
        assertEquals(1, ended)
    }

    @Test fun anAnimationHerBodyDoesNotHaveEndsAtOnce() = runTest {
        val (bridge, sent) = bridge()
        var ended = 0
        bridge.onEnded = { ended += 1 }
        bridge.play("missing", loop = false)
        runCurrent()
        assertEquals(listOf("stop"), sent.types())
        assertEquals(1, ended)
        bridge.play(null, loop = true)
        runCurrent()
        assertEquals(1, ended) // a loop is never over
    }

    @Test fun anAnimationThatTheRendererDoesNotTellAboutEndsByItself() = runTest {
        val (bridge, _) = bridge(listOf(JoiaAnimation(uuid = "wave", steps = listOf(JoiaStep(clip = "c1", speed = 100.0)))), lengths = mapOf("c1" to 0.001))
        bridge.graceSeconds = 0.05
        var ended = 0
        bridge.onEnded = { ended += 1 }
        bridge.play("wave", loop = false)
        runCurrent()
        assertEquals(0, ended)
        // its length and the grace
        sleep(60)
        assertEquals(1, ended)
    }

    @Test fun aPageThatOpensLaterGetsTheStateAsItIs() = runTest {
        val bridge = RendererBridge(backgroundScope)
        bridge.show(BodyFiles(File("/m.vrm")))
        bridge.setToggles(listOf(BodyToggle(mesh = "Hat", hides = false, shown = false)))
        bridge.setColors(listOf(BodyColor(material = "Hair", hue = 90.0, saturation = 1.0, brightness = 1.0, tint = null, glow = 0.0)))
        bridge.setOffline(true)
        val sent = Sent()
        bridge.send = { sent.messages += it }
        assertTrue(sent.messages.isEmpty())
        bridge.pageReady()
        assertEquals(listOf("model", "toggles", "colors", "offline"), sent.types())
        assertEquals(JsonPrimitive("body/model.vrm?1"), sent.messages[0]["src"])
    }

    @Test fun whatSheWasToPlayBeforeHerBodyCameIsPlayedWhenItComes() = runTest {
        val bridge = RendererBridge(backgroundScope)
        val sent = Sent()
        bridge.send = { sent.messages += it }
        bridge.play("idle", loop = true) // no body yet
        bridge.play("wave", loop = false) // a gesture is not waited for
        sent.messages.clear()
        bridge.show(BodyFiles(File("/m.vrm"), mapOf("idle" to JoiaAnimation(uuid = "idle", steps = listOf(JoiaStep(clip = "c1"))))))
        assertEquals(listOf("model", "play"), sent.types())
    }

    @Test fun theModelIsDrawnWhenThePageSaysSo() = runTest {
        val bridge = RendererBridge(backgroundScope)
        val drawn = mutableListOf<Boolean>()
        bridge.onDrawn = { drawn += it }
        bridge.show(BodyFiles(File("/m.vrm")))
        bridge.modelLoaded()
        bridge.show(BodyFiles(File("/n.vrm")))
        assertEquals(listOf(false, true, false), drawn)
    }

    @Test fun noModelStopsTheRenderer() = runTest {
        val (bridge, sent) = bridge()
        bridge.show(BodyFiles.NONE)
        assertEquals(listOf("stop"), sent.types())
        sent.messages.clear()
        bridge.pageReady()
        assertTrue(sent.messages.isEmpty())
    }

    @Test fun theWebViewFindsHerFilesByTheirPaths() = runTest {
        val (bridge, _) = bridge()
        assertEquals("/m.vrm", bridge.files.file("body/model.vrm")?.path)
        assertEquals("/c1.vrma", bridge.files.file("body/clip/c1.vrma")?.path)
        assertNull(bridge.files.file("body/clip/other.vrma"))
        assertNull(bridge.files.file("body/../etc"))
    }
}

/** Serves what the tests say. */
class FakeBodySource(private val info: BodyInfo? = null, private val files: Map<String, File> = emptyMap(), private val error: Exception? = null) : BodySource {
    override suspend fun body(joi: String): BodyInfo? {
        error?.let { throw it }
        return info
    }

    override suspend fun download(file: Download, cache: File): File = files[file.url] ?: throw ServerError(404, "not_found", "No such file")
}

@OptIn(ExperimentalCoroutinesApi::class)
class AvatarModelTest {
    private fun download(name: String) = Download(url = "/api/v1/bodies/b/$name", sha256 = "a".repeat(64), size = 1_500_000, writtenAt = Instant.now(), current = true)

    private fun info(model: Boolean, animations: Boolean, parts: List<BodyPart> = emptyList(), outfits: List<BodyOutfit>? = null) = BodyInfo(
        id = "b", model = if (model) BodyModel(id = "m", joim = download("joim")) else null, parts = parts,
        toggles = listOf(BodyToggle(mesh = "Hat", hides = false, shown = false)),
        animations = BodyAnimations(all = true, animations = emptyList(), joia = if (animations) download("joia") else null),
        outfits = outfits,
    )

    private fun TestScope.avatar(cache: File) = AvatarModel(backgroundScope, cache, StandardTestDispatcher(testScheduler))

    @Test fun herBodyIsDownloadedUnpackedAndShown() = runTest {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val joim = File(folder, "x.joim").apply { writeBytes(BodyFixtures.joim(byteArrayOf(1, 2, 3))) }
            val joia = File(folder, "y.joia").apply {
                writeBytes(BodyFixtures.joia(listOf("c1" to byteArrayOf(4)), listOf(Obj("uuid" to "wave", "steps" to listOf(Obj("clip" to "c1"))))))
            }
            val avatar = avatar(File(folder, "cache"))
            val sent = Sent()
            avatar.bridge.send = { sent.messages += it }
            avatar.load(FakeBodySource(info(model = true, animations = true), mapOf("/api/v1/bodies/b/joim" to joim, "/api/v1/bodies/b/joia" to joia)), "j1")
            avatar.loaded()
            assertEquals(AvatarModel.Status.Shown, avatar.status)
            assertEquals(listOf("model", "toggles"), sent.types())
            avatar.bridge.play("wave", loop = true)
            assertEquals("play", sent.types().last())
            assertNotNull(avatar.bridge.files.file("body/model.vrm"))
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun aModelWithoutAnimationsIsShownToo() = runTest {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val joim = File(folder, "x.joim").apply { writeBytes(BodyFixtures.joim(byteArrayOf(1))) }
            val avatar = avatar(File(folder, "cache"))
            avatar.load(FakeBodySource(info(model = true, animations = false), mapOf("/api/v1/bodies/b/joim" to joim)), "j1")
            avatar.loaded()
            assertEquals(AvatarModel.Status.Shown, avatar.status)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun theSameFilesAreNotShownAgainOnlyHerPartsAreRead() = runTest {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val joim = File(folder, "x.joim").apply { writeBytes(BodyFixtures.joim(byteArrayOf(1))) }
            val files = mapOf("/api/v1/bodies/b/joim" to joim)
            val avatar = avatar(File(folder, "cache"))
            val sent = Sent()
            avatar.bridge.send = { sent.messages += it }
            avatar.load(FakeBodySource(info(model = true, animations = false), files), "j1")
            avatar.loaded()
            assertEquals(listOf("model", "toggles"), sent.types())
            val hat = listOf(BodyPart(id = "mesh:Hat", name = "Hat", state = "off", default = false))
            avatar.load(FakeBodySource(info(model = true, animations = false, parts = hat), files), "j1")
            avatar.loaded()
            assertEquals(listOf("model", "toggles", "toggles"), sent.types()) // no model again
            assertEquals(listOf("Hat"), avatar.parts.map { it.name })
            // her outfits, the one she wears marked (the same files: only what changed is read)
            val outfits = listOf(BodyOutfit(id = "o1", name = "Casual", description = "A hoodie.", worn = false), BodyOutfit(id = "o2", name = "Sailor", worn = true))
            avatar.load(FakeBodySource(info(model = true, animations = false, parts = hat, outfits = outfits), files), "j1")
            avatar.loaded()
            assertEquals(listOf("Casual", "Sailor"), avatar.outfits.map { it.name })
            assertEquals(listOf(false, true), avatar.outfits.map { it.worn })
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun noBodyAndNoModelAreNoBody() = runTest {
        for (source in listOf(FakeBodySource(null), FakeBodySource(info(model = false, animations = false)))) {
            val avatar = avatar(BodyFixtures.temporaryFolder())
            avatar.load(source, "j1")
            avatar.loaded()
            assertEquals(AvatarModel.Status.None, avatar.status)
        }
    }

    @Test fun aFailureIsToldAndKeepsNothingShown() = runTest {
        val avatar = avatar(BodyFixtures.temporaryFolder())
        avatar.load(FakeBodySource(error = ServerError(500, "x", "broken")), "j1")
        avatar.loaded()
        assertEquals(AvatarModel.Status.Failed("broken"), avatar.status)
        avatar.load(FakeBodySource(info(model = true, animations = false)), "j1") // the file is not there
        avatar.loaded()
        assertEquals(AvatarModel.Status.Failed("No such file"), avatar.status)
    }

    @Test fun sizesAreForPeople() {
        assertEquals("1.5 MB", AvatarModel.size(1_500_000))
        assertEquals("12 KB", AvatarModel.size(12_345))
        assertEquals("2.0 GB", AvatarModel.size(2_000_000_000))
        assertEquals("7 bytes", AvatarModel.size(7))
    }
}
