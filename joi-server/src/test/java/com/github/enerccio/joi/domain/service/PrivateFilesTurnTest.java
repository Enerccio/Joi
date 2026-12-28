package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.domain.components.TextModelTypes;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Her files and privacy mode, with the fake model: a private file is there only for a private turn. */
class PrivateFilesTurnTest extends PlatformTestBase {

    private static final String PRIVATE_MODEL = "private-model";

    @Autowired
    private PrivacyService privacy;
    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private AIService aiService;
    @Autowired
    private JoiWorkspaceService workspace;

    private Joi joi;

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.create("Mira");
        joi.setChatModel(createAI().getId());
        joi = joiService.save(joi);
    }

    private AI privateModel() throws Exception {
        OpenAICompatible ai = createAI();
        ai.setModel(PRIVATE_MODEL);
        ai.setModelName(PRIVATE_MODEL);
        TextModelTypes.set(ai, Set.of(TextLLMType.CHAT));
        PrivateModel.set(ai, true);
        return aiService.save(ai);
    }

    private ChatService.Result chat(String text) throws Exception {
        return chatService.chat(joiService.find(joi.getId()), new TurnInput(text, null, false, false), null).get(30, TimeUnit.SECONDS);
    }

    @Test
    void herPrivateFilesAreKeptFromAnExternalModelAndWhatSheWritesInPrivacyModeIsPrivate() throws Exception {
        privateModel();
        var files = workspace.open(joi);
        files.writeText(files.parse("/notes/weather.md"), "sunny", false);
        files.writeText(files.parse("/notes/diagnosis.md"), "the secret diagnosis", false);
        workspace.setPrivate(joi, files.parse("/notes/diagnosis.md"), true);

        // her external chat model: the private file is not there
        llm.enqueue(MockLLMResponse.toolCall("list_files", "{\"recursive\":true}"),
                MockLLMResponse.toolCall("read_file", "{\"path\":\"/notes/diagnosis.md\"}"), MockLLMResponse.text("Only the weather."));
        chat("What files do you have?");
        var requests = llm.getCompletionRequests();
        assertThat(requests.get(requests.size() - 2).getLastMessage().content()).contains("weather.md").doesNotContain("diagnosis");
        assertThat(requests.getLast().getLastMessage().content()).doesNotContain("the secret diagnosis");

        // in privacy mode (on the private model) she reads it, and what she writes is private
        privacy.set(joi, true, PrivacyService.By.USER, null);
        llm.enqueue(MockLLMResponse.toolCall("read_file", "{\"path\":\"/notes/diagnosis.md\"}"),
                MockLLMResponse.toolCall("write_file", "{\"path\":\"/notes/plan.md\",\"content\":\"the treatment\"}"), MockLLMResponse.text("Done."));
        chat("Read my diagnosis and write a plan");
        requests = llm.getCompletionRequests();
        assertThat(requests.get(requests.size() - 2).getLastMessage().content()).contains("the secret diagnosis");
        assertThat(workspace.isPrivate(joi, files.parse("/notes/plan.md"))).isTrue();
        assertThat(workspace.open(joi, JoiWorkspaceService.Access.PUBLIC).stat(files.parse("/notes/plan.md"))).isNull();
    }

    @Test
    void aPrivateChatModelDoesNotSeeHerPrivateFilesWithPrivacyModeOff() throws Exception {
        AI local = privateModel();
        joi.setChatModel(local.getId());
        joi = joiService.save(joi);
        var files = workspace.open(joi);
        files.writeText(files.parse("/images/notes.md"), "public notes", false);
        files.writeText(files.parse("/images/secret.md"), "the secret", false);
        workspace.setPrivate(joi, files.parse("/images/secret.md"), true);

        llm.enqueue(MockLLMResponse.toolCall("list_files", "{\"path\":\"/images\"}"),
                MockLLMResponse.toolCall("read_file", "{\"path\":\"/images/secret.md\"}"), MockLLMResponse.text("Only notes."));
        chat("Read the files in /images");

        var requests = llm.getCompletionRequests();
        assertThat(requests.getLast().getModel()).isEqualTo(PRIVATE_MODEL);
        assertThat(requests.get(requests.size() - 2).getLastMessage().content()).contains("notes.md").doesNotContain("secret");
        assertThat(requests.getLast().getLastMessage().content()).doesNotContain("the secret");
    }
}
