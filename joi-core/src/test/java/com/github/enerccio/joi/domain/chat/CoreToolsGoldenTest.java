package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.bodies.TestCharacter;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * The functions of the core as a model is given them: their order and their full definitions, as in {@code core-tools-golden.json}. They stand
 * before everything else in the prompt of a character of any application, and a change of them makes every model server read its prompts again.
 * After a change that is meant, write the file again with {@code -Djoi.golden.write=true} (the test fails then, so that it never passes by
 * writing) and read its diff. All functions of Joi, the core's among them, are in {@code ToolsGoldenTest} of joi-server.
 */
class CoreToolsGoldenTest extends PlatformTestBase {

    private static final String GOLDEN = "core-tools-golden.json";
    private static final String WRITE = "joi.golden.write";
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();

    @Autowired
    private ChatService chatService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private BodyService bodyService;
    @Autowired
    private ModelService modelService;
    @Autowired
    private AnimationPackService packService;

    /** The functions the model got in a turn. */
    private JsonArray tools(Joi joi, String text) throws Exception {
        llm.enqueue(MockLLMResponse.text("Hi."));
        int before = llm.getCompletionRequests().size();
        chatService.chat(joi, new TurnInput(text, null, false, false), null).get(30, TimeUnit.SECONDS);
        assertThat(llm.getCompletionRequests()).hasSize(before + 1);
        return llm.getCompletionRequests().getLast().getBody().getAsJsonArray("tools");
    }

    private static List<String> names(JsonArray tools) {
        return tools.asList().stream().map(tool -> tool.getAsJsonObject().getAsJsonObject("function").get("name").getAsString()).toList();
    }

    @Test
    void theFunctionsOfTheCoreAreTheRecordedOnesInTheRecordedOrder() throws Exception {
        login();
        // a model that sees images, as in ToolsGoldenTest
        OpenAICompatible ai = createAI();
        ai.setMultimodal(true);
        ai = (OpenAICompatible) aiService.save(ai);
        Joi joi = joiService.create("Mira");
        joi.setChatModel(ai.getId());
        joi = joiService.save(joi);
        TestCharacter.embody(joi, modelService, bodyService, packService);

        JsonArray tools = tools(joi, "Hello");
        // the same in the next turn, to the byte
        assertThat(PRETTY.toJson(tools(joi, "Hello again"))).isEqualTo(PRETTY.toJson(tools));

        String actual = PRETTY.toJson(tools) + "\n";
        if (Boolean.getBoolean(WRITE)) {
            // Surefire gives the module's folder; an IDE runs in it
            Path file = Path.of(System.getProperty("basedir", "."), "src", "test", "resources")
                    .resolve(getClass().getPackageName().replace('.', '/')).resolve(GOLDEN);
            Files.createDirectories(file.getParent());
            Files.writeString(file, actual);
            fail("Written: " + file + ". Read its diff and run the test again without -D" + WRITE);
        }
        String golden;
        try (InputStream in = getClass().getResourceAsStream(GOLDEN)) {
            assertThat(in).as(GOLDEN + " (written with -D" + WRITE + "=true)").isNotNull();
            golden = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        assertThat(names(tools)).as("the order of the functions").containsExactlyElementsOf(names(JsonParser.parseString(golden).getAsJsonArray()));
        assertThat(actual).as("the definitions of the functions").isEqualTo(golden);
    }
}
