package com.github.enerccio.joi.ui.dialogs.joi;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.MessagePromptService;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.test.ComponentTree;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.github.enerccio.llm.commons.ui.dialogs.PromptViewerDialog;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The prompt info of a message and her prompt history in the Chats tab: what was sent to the model, as stored with the messages. */
class MessagePromptViewerTest extends PlatformTestBase {

    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private MessagePromptService messagePromptService;
    @Autowired
    private ChatService chatService;

    private UI ui;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        ui = null;
    }

    @Test
    void theStoredPromptIsShownUnderItsRoles() {
        String json = """
                [{"role":"system","content":"You are Mira."},
                 {"role":"user","content":"Look","attachments":[{"name":"a.png","mimeType":"image/png","size":12}]},
                 {"role":"assistant","content":"","tool_calls":[{"id":"c1","name":"recall","arguments":"{\\"q\\":\\"x\\"}"}]},
                 {"role":"tool","content":"nothing","tool_call_id":"c1"}]""";
        String text = MessagePromptViewer.formatPrompt(json);
        assertThat(text).startsWith("── SYSTEM ──\nYou are Mira.")
                .contains("── USER ──\nLook\n[a.png, image/png, 12 B]")
                .contains("→ recall {\"q\":\"x\"} (c1)")
                .contains("── TOOL (c1) ──\nnothing");
        // a prompt stored in another form is shown as it is
        assertThat(MessagePromptViewer.formatPrompt("not json {")).isEqualTo("not json {");
    }

    @Test
    void herFunctionsAreShownFirstAsTheModelGetsThem() {
        String json = """
                [{"role":"functions","content":"shelf\\nLists the books\\n{\\"type\\":\\"object\\"}"},
                 {"role":"system","content":"You are Mira."}]""";
        assertThat(MessagePromptViewer.formatPrompt(json)).startsWith("── FUNCTIONS ──\nshelf\nLists the books\n{")
                .contains("── SYSTEM ──\nYou are Mira.");
    }

    @Test
    void aTurnsPromptIsItsInfoAndHerLatestMessagesAreTheHistory() throws Exception {
        Joi joi = joiService.create("Mira");
        OpenAICompatible ai = createAI();
        joi.setChatModel(ai.getId());
        joi = joiService.save(joi);
        llm.enqueue(MockLLMResponse.text("Hello there."));
        JoiDialog joiDialog = new JoiDialog(joiService.find(joi.getId()));
        joiDialog.create();
        joiDialog.getChatsPart().sendForTest("Say hello", List.of());
        long end = System.currentTimeMillis() + 30_000;
        while (chatMessageService.findLatest(joi, 10).isEmpty() && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        ChatMessage turn = chatMessageService.findLatest(joi, 10).getFirst();
        // the prompt is stored with the message at the end of the turn
        while (messagePromptService.findByMessage(turn) == null && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        ChatMessage note = chatService.log(joi, "task.approved", "Approved");

        MessagePromptViewer viewer = new MessagePromptViewer();
        assertThat(viewer.request(turn)).contains("── SYSTEM ──").contains("── USER ──").contains("Say hello");
        // the history: her messages that went to a model, newest first; a note of the system is not one
        ChatMessage older = new ChatMessage();
        older.setJoi(joi);
        older.setType(ChatMessageType.USER);
        older.setSentAt(new Date(1_000L));
        older.setInput("long ago");
        older.setResponse("then");
        chatMessageService.save(older);
        assertThat(viewer.history(joi)).extracting(ChatMessage::getInput).containsExactly("Say hello", "long ago");
        assertThat(viewer.history(joi)).noneMatch(m -> m.getId().equals(note.getId()));
        // a message stored without a prompt says so
        assertThat(viewer.request(older)).contains("No prompt was stored");

        assertThat(viewer.response(turn)).isEqualTo("Hello there.");
        assertThat(viewer.details(turn)).contains("Model: ").contains("Sent: ");
        assertThat(viewer.tools(turn)).isEmpty();

        PromptViewerDialog<ChatMessage> info = viewer.openInfo(turn);
        assertThat(info.isOpened()).isTrue();
        assertThat(info.getHeaderTitle()).startsWith("Prompt info");
        info.close();
        PromptViewerDialog<ChatMessage> history = viewer.openHistory(joiService.find(joi.getId()));
        assertThat(history.isOpened()).isTrue();
        assertThat(ComponentTree.all(history, com.vaadin.flow.component.grid.Grid.class).findFirst()).isPresent();
        history.close();
    }
}
