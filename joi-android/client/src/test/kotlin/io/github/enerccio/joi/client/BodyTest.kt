package io.github.enerccio.joi.client

import io.github.enerccio.joi.client.BodyFixtures.Obj
import io.github.enerccio.joi.client.body.Cbor
import io.github.enerccio.joi.client.body.ContainerError
import io.github.enerccio.joi.client.body.JoiaFile
import io.github.enerccio.joi.client.body.JoiaStep
import io.github.enerccio.joi.client.body.JoimFile
import io.github.enerccio.joi.protocol.Download
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.net.URI
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CborTest {
    @Test fun readsWhatTheMetadataHolds() {
        val value = Cbor.decode(
            BodyFixtures.cbor(Obj("name" to "Jumping jacks", "loop" to false, "count" to 3, "down" to -7, "speed" to 1.25, "steps" to listOf(Obj("clip" to "a")))),
        ) as JsonObject
        assertEquals(JsonPrimitive("Jumping jacks"), value["name"])
        assertEquals(JsonPrimitive(false), value["loop"])
        assertEquals(JsonPrimitive(3L), value["count"])
        assertEquals(JsonPrimitive(-7L), value["down"])
        assertEquals(JsonPrimitive(1.25), value["speed"])
        assertEquals(JsonArray(listOf(JsonObject(mapOf("clip" to JsonPrimitive("a"))))), value["steps"])
    }

    @Test fun readsHalfFloatsIndefiniteItemsAndTags() {
        assertEquals(JsonPrimitive(1.0), Cbor.decode(bytes(0xF9, 0x3C, 0x00)))
        assertEquals(JsonArray(listOf(JsonPrimitive(1L), JsonPrimitive(2L))), Cbor.decode(bytes(0x9F, 0x01, 0x02, 0xFF)))
        assertEquals(JsonPrimitive(1363896240L), Cbor.decode(bytes(0xC1, 0x1A, 0x51, 0x4B, 0x67, 0xB0)))
        assertEquals(JsonPrimitive("ab"), Cbor.decode(bytes(0x7F, 0x61, 0x61, 0x61, 0x62, 0xFF)))
    }

    @Test fun refusesWhatIsDamaged() {
        assertFailsWith<Cbor.Failure> { Cbor.decode(bytes(0x82, 0x01)) } // an array that ends
        assertFailsWith<Cbor.Failure> { Cbor.decode(bytes(0x01, 0x02)) } // bytes after it
        assertFailsWith<Cbor.Failure> { Cbor.decode(bytes(0xA1, 0x01, 0x02)) } // a key that is not text
        assertFailsWith<Cbor.Failure> { Cbor.decode(ByteArray(100) { 0x81.toByte() }) } // too deep
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}

class ContainerTest {
    @Test fun aJoimGivesItsModel() {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val model = "a model of hundreds of megabytes".encodeToByteArray()
            val file = File(folder, "body.joim")
            // a section of a kind it does not know is skipped
            file.writeBytes(BodyFixtures.joim(model, extra = BodyFixtures.section("NEW ", byteArrayOf(9, 9))))
            val out = File(folder, "model.vrm")
            assertTrue(JoimFile.read(file, out).hasModel)
            assertContentEquals(model, out.readBytes())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun aDamagedModelIsRefusedAndLeavesNoFile() {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val file = File(folder, "body.joim").apply { writeBytes(BodyFixtures.joim(byteArrayOf(1, 2, 3, 4), corrupt = true)) }
            val out = File(folder, "model.vrm")
            assertFailsWith<ContainerError> { JoimFile.read(file, out) }
            assertFalse(out.exists())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun notAJoimAndANewerOneAreRefused() {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val file = File(folder, "x.joim").apply { writeText("this is a text") }
            assertFailsWith<ContainerError> { JoimFile.read(file, File(folder, "m")) }
            val newer = BodyFixtures.joim(byteArrayOf(1)).also { it[5] = 2 } // major 2
            file.writeBytes(newer)
            assertFailsWith<ContainerError> { JoimFile.read(file, File(folder, "m")) }
            file.writeBytes(ByteArray(0))
            assertFailsWith<ContainerError> { JoimFile.read(file, File(folder, "m")) }
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun aJoiaGivesItsAnimationsAndClips() {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val animation = Obj(
                "uuid" to "wave", "name" to "Wave", "loop" to true,
                "steps" to listOf(Obj("clip" to "c1", "loop" to false, "speed" to 1.5, "inPlace" to true, "rotation" to listOf(0.0, 0.5, 0.0, 0.5), "translation" to listOf(0.0, 0.0, -0.35), "blend" to 0.25)),
            )
            val file = File(folder, "body.joia").apply {
                writeBytes(BodyFixtures.joia(listOf("c1" to byteArrayOf(1, 2, 3), "c2" to byteArrayOf(4, 5)), listOf(animation), extra = true))
            }
            val contents = JoiaFile.read(file) { index, _ -> File(folder, "$index.vrma") }
            assertEquals(listOf("c1", "c2"), contents.clips.map { it.uuid })
            assertEquals(1.5, contents.clips[0].duration)
            assertEquals("Wave", contents.animations.single().name)
            assertEquals(listOf(JoiaStep("c1", loop = false, speed = 1.5, inPlace = true, rotation = listOf(0.0, 0.5, 0.0, 0.5), translation = listOf(0.0, 0.0, -0.35), blend = 0.25)), contents.animations[0].steps)
            assertContentEquals(byteArrayOf(1, 2, 3), File(folder, "0.vrma").readBytes())
            assertContentEquals(byteArrayOf(4, 5), File(folder, "1.vrma").readBytes())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun aJoiaWithTooFewOrTooManyClipsIsRefused() {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val file = File(folder, "body.joia")
            file.writeBytes(BodyFixtures.joia(listOf("c1" to byteArrayOf(1)), emptyList()) + BodyFixtures.section("VRMA", byteArrayOf(2)))
            assertFailsWith<ContainerError> { JoiaFile.read(file) { _, _ -> null } }
            val full = BodyFixtures.joia(listOf("c1" to byteArrayOf(1), "c2" to byteArrayOf(2)), emptyList())
            file.writeBytes(full.copyOf(full.size - (4 + 8 + 32 + 1))) // the last clip is missing
            assertFailsWith<ContainerError> { JoiaFile.read(file) { _, _ -> null } }
        } finally {
            folder.deleteRecursively()
        }
    }
}

class DownloadTest {
    private val server = URI("https://joi.example.com")

    private fun file(body: String, url: String = "/api/v1/bodies/b1/joim") =
        Download(url = url, sha256 = BodyFixtures.hex(body.encodeToByteArray()), size = body.length.toLong(), writtenAt = Instant.now(), current = true)

    private fun client(http: FakeHttp, token: String = "t") = JoiClient(server, MemoryCredentialStore(Credentials(token = token)), http)

    @Test fun aFileIsDownloadedCheckedAndKeptByItsHash() = runBlocking<Unit> {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val http = FakeHttp { 200 to "the model" }
            val client = client(http, "joi_abc")
            val download = file("the model")
            val kept = client.download(download, folder)
            assertEquals(download.sha256 + ".joim", kept.name)
            assertEquals("the model", kept.readText())
            assertEquals("/api/v1/bodies/b1/joim", http.recorded.first().path)
            assertEquals("Bearer joi_abc", http.recorded.first().authorization)
            // the next time it is in the cache
            client.download(download, folder)
            assertEquals(1, http.recorded.size)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun theAddressTheServerWasReachedAtDoesNotCount() = runBlocking<Unit> {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val http = FakeHttp { 200 to "clips" }
            client(http).download(file("clips", url = "http://localhost:8080/api/v1/bodies/b1/joia?v=2"), folder)
            assertEquals("/api/v1/bodies/b1/joia?v=2", http.recorded.first().path)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun aFileThatIsNotWhatTheServerSaidIsNotKept() = runBlocking<Unit> {
        val folder = BodyFixtures.temporaryFolder()
        try {
            assertFailsWith<ServerError> { client(FakeHttp { 200 to "something else" }).download(file("the model"), folder) }
            assertEquals(0, folder.listFiles()!!.size)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun aHashThatCouldLeadOutOfTheCacheIsRefused() = runBlocking<Unit> {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val http = FakeHttp { 200 to "x" }
            val bad = Download(url = "/x/joim", sha256 = "../../etc/passwd", size = 1, writtenAt = Instant.now(), current = true)
            assertFailsWith<ServerError> { client(http).download(bad, folder) }
            assertTrue(http.recorded.isEmpty())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun anErrorOfTheServerIsItsError() = runBlocking<Unit> {
        val folder = BodyFixtures.temporaryFolder()
        try {
            val error = assertFailsWith<ServerError> { client(FakeHttp { 404 to """{"code":"not_found","message":"No such file"}""" }).download(file("x"), folder) }
            assertEquals(404, error.status)
            assertEquals("not_found", error.code)
        } finally {
            folder.deleteRecursively()
        }
    }
}
