package io.github.enerccio.joi.app

import io.github.enerccio.joi.app.core.ChatModel
import io.github.enerccio.joi.app.core.HistorySource
import io.github.enerccio.joi.client.ServerError
import io.github.enerccio.joi.client.safeName
import io.github.enerccio.joi.protocol.ChatHistory
import io.github.enerccio.joi.protocol.FileOffer
import io.github.enerccio.joi.protocol.ToolCall
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A source whose offered files are written into the folder asked for. */
class FakeFiles : HistorySource {
    override suspend fun history(joi: String, limit: Int, before: String?) = ChatHistory(messages = emptyList(), more = false)

    override suspend fun offeredFile(offer: FileOffer, folder: File): File {
        if (offer.offer == "gone") throw ServerError(404, "not_found", "No such offer")
        val dir = File(folder, offer.offer).apply { mkdirs() }
        return File(dir, safeName(offer.name)).apply { writeText("pdf") }
    }
}

/** Her offers of files: shown at once and answered, downloaded only when the user saves one. */
class FileOfferTest {

    private fun call(offer: String, path: String = "/api/v1/jois/j1/offers/abc") = ToolCall(
        callId = "c1", tool = "offer_file", timeoutSeconds = 60,
        arguments = buildJsonObject {
            put("offer", offer); put("name", "../study.pdf"); put("size", 2_500_000); put("mimeType", "application/pdf")
            put("path", path); put("expiresAt", "2026-12-11T10:00:00Z"); put("note", "The study")
        },
    )

    @Test fun anOfferIsShownAnsweredAtOnceAndDownloadedOnlyWhenSaved() = runTest {
        val chat = ChatModel(backgroundScope, "j1", "Joi", FakeFiles(), FakeLink())
        val result = chat.handleTool(call("abc"))
        assertTrue(result.ok)
        assertTrue(result.content.contains("_study.pdf") && result.content.contains("2.4 MB"), result.content)
        assertEquals(listOf("The study"), chat.fileOffers.map { it.note })
        chat.handleTool(call("abc"))
        assertEquals(1, chat.fileOffers.size)
        assertEquals("bad_arguments", chat.handleTool(call("x", "https://elsewhere.example/x")).error)
        assertEquals("unknown_tool", chat.handleTool(ToolCall(callId = "c2", tool = "reboot", arguments = JsonObject(emptyMap()), timeoutSeconds = 60)).error)

        val folder = Files.createTempDirectory("offers").toFile()
        try {
            val file = chat.download(chat.fileOffers.first(), folder)!!
            assertEquals("_study.pdf", file.name)
            chat.dismiss(chat.fileOffers.first())
            assertTrue(chat.fileOffers.isEmpty())

            chat.handleTool(call("gone"))
            assertNull(chat.download(chat.fileOffers.first(), folder))
            assertTrue(chat.offerNote!!.contains("No such offer"))
        } finally {
            folder.deleteRecursively()
        }
    }
}
