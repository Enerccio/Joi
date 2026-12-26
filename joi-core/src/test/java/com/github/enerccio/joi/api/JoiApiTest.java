package com.github.enerccio.joi.api;

import com.github.enerccio.joi.api.ApiFixtures.Answer;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.chat.JoiInference;
import com.github.enerccio.llm.commons.domain.service.InferenceSession;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.*;
import com.github.enerccio.joi.protocol.JoiProtocol;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.api.ApiConfiguration;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMRequest;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.github.enerccio.joi.api.ApiFixtures.JOI_ACCESS;
import static com.github.enerccio.joi.api.ApiFixtures.valid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Joi's API without HTTP: the auth (the platform's keys and no auth, its scopes; the OAuth endpoints are the platform's and tested
 * there), the assistants, and chat on the fake model, whole
 * and streamed. Every answer is checked against the schemas of joi-protocol. The calls the assistant adds are in {@code AssistantApiTest} of joi-server.
 */
class JoiApiTest extends PlatformTestBase {

    @Autowired
    private com.github.enerccio.llm.commons.domain.service.InferenceServices inferenceServices;

    @Autowired
    private com.github.enerccio.joi.domain.service.SummaryService summaryService;

    @Autowired
    private JoiApi api;
    @Autowired
    private ApiConfiguration configuration;
    @Autowired
    private ApiAccessService apiAccessService;
    @Autowired
    private ApiKeyService apiKeyService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private MessagePromptService messagePromptService;
    @Autowired
    private com.github.enerccio.joi.domain.chat.ChatService chatService;

    private User user;
    private Joi joi;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        user = login();
        joi = joiService.create("Kairo");
        token = apiKeyService.create("test", Set.of(ApiScope.READ, ApiScope.WRITE), null).token();
    }

    @AfterEach
    void tearDown() throws Exception {
        configuration.setNoAuth(false);
        configuration.setNoAuthUser(null);
        configuration.setLocalSocket(null);
        loginAdmin();
        apiAccessService.save(JOI_ACCESS);
    }

    // ----------------------------------------------------------------------------------------------------------------

    private Answer call(String method, String path, String authorization, String body, String... headers) throws IOException {
        return ApiFixtures.call(api, method, path, authorization, body, headers);
    }

    private Answer get(String path) throws IOException {
        return call("GET", path, "Bearer " + token, null);
    }

    private void useModel() throws Exception {
        OpenAICompatible ai = createAI();
        joi.setChatModel(ai.getId());
        joi = joiService.save(joi);
    }

    // ----------------------------------------------------------------------------------------------------------------
    // the server and the auth
    // ----------------------------------------------------------------------------------------------------------------

    @Test
    void serverInfoNeedsNoAuthAndSaysWhatIsOffered() throws Exception {
        Answer answer = call("GET", "/api/v1", null, null);
        assertThat(answer.status).isEqualTo(200);
        valid("ServerInfo", answer.body);
        // the version of the application, as the login page shows it
        assertThat(answer.json().get("version").getAsString()).isEqualTo(BuildInfo.current().getVersion());
        JsonObject auth = answer.json().getAsJsonObject("auth");
        assertThat(auth.getAsJsonArray("methods").asList().stream().map(JsonElement::getAsString)).containsExactly("oauth", "token");
        assertThat(auth.getAsJsonObject("oauth").get("token").getAsString()).isEqualTo("http://joi.test:8080/oauth/token");

        configuration.setNoAuth(true);
        loginAdmin();
        apiAccessService.save(new ApiAccess(true, false, true, 60, 90));
        Answer later = call("GET", "/api/v1/", null, null);
        valid("ServerInfo", later.body);
        assertThat(later.json().getAsJsonObject("auth").getAsJsonArray("methods").asList().stream().map(JsonElement::getAsString))
                .containsExactly("token", "none");
        assertThat(later.json().getAsJsonObject("auth").get("oauth").isJsonNull()).isTrue();
    }

    @Test
    void theVersionIsTheOneOfTheApplication() throws Exception {
        BuildInfo before = BuildInfo.current();
        Properties build = new Properties();
        build.setProperty("roleplay-version", "7.3.1");
        try {
            BuildInfo.install(new BuildInfo("Roleplay", build, "roleplay", new Properties()));
            assertThat(call("GET", "/api/v1", null, null).json().get("version").getAsString()).isEqualTo("7.3.1");
        } finally {
            BuildInfo.install(before);
        }
    }

    @Test
    void withoutValidCredentialsTheCallIsUnauthorized() throws Exception {
        Answer none = call("GET", "/api/v1/jois", null, null);
        assertThat(none.status).isEqualTo(401);
        assertThat(none.headers).containsKey("WWW-Authenticate");
        valid("ApiError", none.body);
        assertThat(none.json().get("code").getAsString()).isEqualTo("unauthorized");

        assertThat(call("GET", "/api/v1/jois", "Bearer joi_aaaaaaaaaaaa_nope", null).status).isEqualTo(401);
        assertThat(call("GET", "/api/v1/jois", "Bearer " + token + "x", null).status).isEqualTo(401);
        assertThat(call("GET", "/api/v1/jois", "Basic abc", null).status).isEqualTo(401);
    }

    @Test
    void aTokenActsForItsUserUntilRevokedOrTurnedOff() throws Exception {
        Answer me = get("/api/v1/me");
        assertThat(me.status).isEqualTo(200);
        valid("Me", me.body);
        assertThat(me.json().get("login").getAsString()).isEqualTo(user.getLogin());
        assertThat(me.json().get("method").getAsString()).isEqualTo("token");

        loginAdmin();
        apiAccessService.save(new ApiAccess(false, true, true, 60, 90));
        assertThat(get("/api/v1/me").status).isEqualTo(401);
        apiAccessService.save(JOI_ACCESS);
        assertThat(get("/api/v1/me").status).isEqualTo(200);

        loginAs(user);
        String uuid = apiKeyService.findAllForUser().getFirst().getUuid();
        assertThat(apiKeyService.revoke(uuid)).isTrue();
        assertThat(get("/api/v1/me").status).isEqualTo(401);
    }

    @Test
    void noTokensWhenTheAdministratorTurnedThemOff() throws Exception {
        loginAdmin();
        apiAccessService.save(new ApiAccess(false, true, true, 60, 90));
        loginAs(user);
        assertThatThrownBy(() -> apiKeyService.create("again", Set.of(ApiScope.READ), null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void noAuthActsAsTheFirstAdministratorOrTheConfiguredUser() throws Exception {
        assertThat(call("GET", "/api/v1/me", null, null).status).isEqualTo(401);
        configuration.setNoAuth(true);
        Answer me = call("GET", "/api/v1/me", null, null);
        assertThat(me.status).isEqualTo(200);
        assertThat(me.json().get("method").getAsString()).isEqualTo("none");
        User admin = userService.findByName(me.json().get("login").getAsString());
        assertThat(admin.isAdmin()).isTrue();

        configuration.setNoAuthUser(user.getLogin());
        assertThat(call("GET", "/api/v1/me", null, null).json().get("login").getAsString()).isEqualTo(user.getLogin());
        // a credential that is sent must still be valid
        assertThat(call("GET", "/api/v1/me", "Bearer joi_aaaaaaaaaaaa_nope", null).status).isEqualTo(401);
    }

    // ----------------------------------------------------------------------------------------------------------------
    // the assistants
    // ----------------------------------------------------------------------------------------------------------------

    @Test
    void listsAndDescribesOnlyTheUsersAssistants() throws Exception {
        User other = createUser();
        loginAs(other);
        Joi theirs = joiService.create("Not yours");
        loginAs(user);

        Answer list = get("/api/v1/jois");
        assertThat(list.status).isEqualTo(200);
        valid("JoiList", list.body);
        JsonArray jois = list.json().getAsJsonArray("jois");
        assertThat(jois).hasSize(1);
        assertThat(jois.get(0).getAsJsonObject().get("id").getAsString()).isEqualTo(joi.getUuid());
        assertThat(jois.get(0).getAsJsonObject().get("name").getAsString()).isEqualTo("Kairo");
        assertThat(jois.get(0).getAsJsonObject().get("lastChatted").isJsonNull()).isTrue();

        Answer info = get("/api/v1/jois/" + joi.getUuid());
        assertThat(info.status).isEqualTo(200);
        valid("JoiInfo", info.body);
        assertThat(info.json().get("wakeWord").getAsString()).isEqualTo("Hey Kairo");
        assertThat(info.json().get("chatModel").isJsonNull()).isTrue();
        assertThat(info.json().get("voice").isJsonNull()).isTrue();
        JsonObject animations = info.json().getAsJsonObject("animations");
        assertThat(animations.get("sleeping").isJsonNull()).isTrue();
        assertThat(animations.getAsJsonArray("idle")).isEmpty();

        Answer notYours = get("/api/v1/jois/" + theirs.getUuid());
        assertThat(notYours.status).isEqualTo(404);
        valid("ApiError", notYours.body);
        assertThat(get("/api/v1/nothing").status).isEqualTo(404);
    }

    /**
     * The core's calls with the fields they answer, and what every other one, one of an assistant's too, is told ({@code core-api-routes.txt}):
     * for a key that may read and write, for one that only reads, and without credentials. Joi's are in {@code AssistantApiTest}.
     */
    @Test
    void everyCallOfTheCoreIsAnsweredByItsRouteOrIsNotFound() throws Exception {
        String readOnly = apiKeyService.create("reader", Set.of(ApiScope.READ), null).token();
        List<String> calls = List.of("GET /me", "get /me/", "POST /me", "GET /jois", "POST /jois", "GET /jois/", "GET /jois/nobody", "DELETE HER",
                "GET HER/chat", "GET /jois/nobody/chat", "PUT HER/chat", "POST HER/chat", "GET HER/images", "POST /jois/nobody/images", "GET /images/none",
                "GET /images", "GET HER/body", "GET /jois/nobody/body", "GET /models/none/joim", "GET /models/none", "GET /bodies/none/joia", "GET /bodies/none/joim",
                "GET HER/tasks", "POST HER/tasks/none/approve", "GET HER/auto-approved", "GET HER/offers/none", "GET /hooks", "POST /hooks/ext/name/HER",
                "GET /admin", "GET /admin/update", "GET /nothing", "GET HER/nothing", "GET HER/chat/more");
        try (var expected = getClass().getResourceAsStream("core-api-routes.txt")) {
            assertThat(ApiFixtures.answers(api, joi, calls, "Bearer " + token, "Bearer " + readOnly, null))
                    .isEqualTo(new String(expected.readAllBytes(), StandardCharsets.UTF_8).strip());
        }
    }

    // ----------------------------------------------------------------------------------------------------------------
    // chat
    // ----------------------------------------------------------------------------------------------------------------

    @Test
    void chatWithoutAModelIsAConflict() throws Exception {
        Answer answer = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\"}");
        assertThat(answer.status).isEqualTo(409);
        assertThat(answer.json().get("code").getAsString()).isEqualTo("no_model");
        assertThat(call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \" \"}").status).isEqualTo(400);
        assertThat(call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{nope").status).isEqualTo(400);
    }

    @Test
    void chatAnswersWholeStoresTheTurnAndKeepsTheHistory() throws Exception {
        useModel();
        llm.enqueue(MockLLMResponse.text("Hello, Peter.").withReasoning("He said hi."), MockLLMResponse.text("Still here."));

        Answer first = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token,
                "{\"text\": \"Hi!\", \"reasoning\": true, \"node\": \"kitchen\"}");
        assertThat(first.status).as(first.body).isEqualTo(200);
        valid("ChatReply", first.body);
        JsonObject reply = first.json();
        assertThat(reply.get("text").getAsString()).isEqualTo("Hello, Peter.");
        assertThat(reply.get("reasoning").getAsString()).isEqualTo("He said hi.");
        assertThat(reply.get("audio").isJsonNull()).isTrue();
        assertThat(reply.get("mood").getAsString()).isNotBlank();

        MockLLMRequest request = llm.lastCompletionRequest();
        String system = request.getMessages("system").getFirst();
        assertThat(system).contains("You are Kairo").contains("kitchen");

        ChatMessage stored = chatMessageService.findLatest(joi, 5).getLast();
        assertThat(stored.getUuid()).isEqualTo(reply.get("messageId").getAsString());
        assertThat(stored.getInput()).isEqualTo("Hi!");
        assertThat(stored.getResponse()).isEqualTo("Hello, Peter.");
        assertThat(stored.getResponseReasoning()).isEqualTo("He said hi.");
        assertThat(stored.getNode()).isEqualTo("kitchen");
        assertThat(messagePromptService.findByMessage(stored).getBuiltPrompt()).contains("Hi!");

        Answer second = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Still there?\"}");
        assertThat(second.json().get("text").getAsString()).isEqualTo("Still here.");
        // without asking for it, no reasoning
        assertThat(second.json().get("reasoning").isJsonNull()).isTrue();
        List<MockLLMRequest.Message> messages = llm.lastCompletionRequest().getMessages();
        List<String> contents = messages.stream().map(MockLLMRequest.Message::content).toList();
        // the first message of the prompt has the line of when it was said before it
        assertThat(contents.get(1)).startsWith("[").endsWith("]\nHi!");
        assertThat(contents).containsSubsequence(contents.get(1), "Hello, Peter.", "Still there?");

        Answer listed = get("/api/v1/jois");
        assertThat(listed.json().getAsJsonArray("jois").get(0).getAsJsonObject().get("lastChatted").isJsonNull()).isFalse();
        // the mood of the day stays
        assertThat(second.json().get("mood").getAsString()).isEqualTo(reply.get("mood").getAsString());

        // her history, oldest first, paged back
        Answer history = get("/api/v1/jois/" + joi.getUuid() + "/chat");
        assertThat(history.status).as(history.body).isEqualTo(200);
        valid("ChatHistory", history.body);
        JsonArray entries = history.json().getAsJsonArray("messages");
        assertThat(entries).hasSize(2);
        JsonObject said = entries.get(0).getAsJsonObject();
        assertThat(said.get("id").getAsString()).isEqualTo(reply.get("messageId").getAsString());
        assertThat(said.get("type").getAsString()).isEqualTo("user");
        assertThat(said.get("text").getAsString()).isEqualTo("Hi!");
        assertThat(said.get("node").getAsString()).isEqualTo("kitchen");
        assertThat(said.get("reply").getAsString()).isEqualTo("Hello, Peter.");
        assertThat(entries.get(1).getAsJsonObject().get("reply").getAsString()).isEqualTo("Still here.");
        assertThat(history.json().get("more").getAsBoolean()).isFalse();

        Answer latest = get("/api/v1/jois/" + joi.getUuid() + "/chat?limit=1");
        assertThat(latest.json().getAsJsonArray("messages")).hasSize(1);
        assertThat(latest.json().get("more").getAsBoolean()).isTrue();
        String last = latest.json().getAsJsonArray("messages").get(0).getAsJsonObject().get("id").getAsString();
        Answer earlier = get("/api/v1/jois/" + joi.getUuid() + "/chat?limit=1&before=" + last);
        assertThat(earlier.json().getAsJsonArray("messages").get(0).getAsJsonObject().get("text").getAsString()).isEqualTo("Hi!");
        assertThat(earlier.json().get("more").getAsBoolean()).isFalse();
        assertThat(get("/api/v1/jois/" + joi.getUuid() + "/chat?limit=0").status).isEqualTo(400);
        assertThat(get("/api/v1/jois/" + joi.getUuid() + "/chat?before=nope").status).isEqualTo(404);
    }

    @Test
    void chatStreamsTheTextThenTheReplyThenDone() throws Exception {
        useModel();
        llm.enqueue(MockLLMResponse.chunks("Hel", "lo ", "there."));
        Answer answer = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\"}",
                "Accept", JoiProtocol.EVENT_STREAM);
        assertThat(answer.contentType).isEqualTo(JoiProtocol.EVENT_STREAM);
        List<String> names = answer.eventNames();
        assertThat(names).startsWith("text").endsWith("reply", "done").doesNotContain("error", "audio");
        StringBuilder text = new StringBuilder();
        for (String[] event : answer.events) {
            switch (event[0]) {
                case "text" -> {
                    valid("TextDelta", event[1]);
                    text.append(JsonParser.parseString(event[1]).getAsJsonObject().get("delta").getAsString());
                }
                case "reply" -> valid("ChatReply", event[1]);
                case "done" -> valid("Done", event[1]);
                default -> {
                }
            }
        }
        assertThat(text.toString()).isEqualTo("Hello there.");
        assertThat(answer.event("reply").get("text").getAsString()).isEqualTo("Hello there.");
        assertThat(answer.event("done").get("messageId").getAsString()).isEqualTo(answer.event("reply").get("messageId").getAsString());

        // "stream": true does the same
        llm.enqueue(MockLLMResponse.text("Again."));
        Answer again = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\", \"stream\": true}");
        assertThat(again.eventNames()).endsWith("reply", "done");
    }

    @Test
    void aFailingModelIsReported() throws Exception {
        useModel();
        llm.fallback(MockLLMResponse.error(500, "the model is down"));
        Answer whole = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\"}");
        assertThat(whole.status).isEqualTo(502);
        assertThat(whole.json().get("code").getAsString()).isEqualTo("model_failed");

        Answer streamed = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\", \"stream\": true}");
        assertThat(streamed.eventNames()).endsWith("error");
        valid("ApiError", streamed.events.getLast()[1]);
        assertThat(chatMessageService.hasAny(joi)).isFalse();
    }

    @Test
    void aReadOnlyKeyReadsButChangesNothing() throws Exception {
        String reader = apiKeyService.create("reader", Set.of(ApiScope.READ), null).token();
        assertThat(call("GET", "/api/v1/jois", "Bearer " + reader, null).status).isEqualTo(200);
        Answer denied = call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + reader, "{\"text\": \"Hi\"}");
        assertThat(denied.status).isEqualTo(403);
        valid("ApiError", denied.body);
        assertThat(denied.json().get("code").getAsString()).isEqualTo("forbidden");
        Answer me = call("GET", "/api/v1/me", "Bearer " + reader, null);
        assertThat(me.json().getAsJsonArray("scopes").asList().stream().map(JsonElement::getAsString)).containsExactly("READ");
    }

    // ----------------------------------------------------------------------------------------------------------------
    // her mood, the notes and the summaries in her history
    // ----------------------------------------------------------------------------------------------------------------

    @Test
    void anOlderCopyEditedInHerDialogKeepsHerMoodOfTheDay() throws Exception {
        Joi edited = joiService.find(joi.getId());
        useModel();
        llm.reply("Hi.");
        call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\"}");
        String mood = joiService.find(joi.getId()).getMood();
        assertThat(mood).isNotNull();

        // the dialog read her before the turn and changes her through update
        joiService.update(edited, j -> j.setWakeWord("hey there"));
        Joi stored = joiService.find(joi.getId());
        assertThat(stored.getMood()).isEqualTo(mood);
        assertThat(stored.getWakeWord()).isEqualTo("hey there");

        // and a turn holding a copy from before the edit writes only the mood
        joiService.saveMood(edited, "other", new java.util.Date());
        stored = joiService.find(joi.getId());
        assertThat(stored.getWakeWord()).isEqualTo("hey there");
        assertThat(stored.getMood()).isEqualTo("other");
    }

    @Test
    void aNoteIsInTheHistoryAsALogEntry() throws Exception {
        useModel();
        llm.reply("Hi.");
        call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\"}");
        chatService.log(joi, "task.approved", "Approved by the user: web_search \"x\"");
        Answer history = get("/api/v1/jois/" + joi.getUuid() + "/chat");
        valid("ChatHistory", history.body);
        JsonArray messages = history.json().getAsJsonArray("messages");
        JsonObject note = messages.get(messages.size() - 1).getAsJsonObject();
        assertThat(note.get("type").getAsString()).isEqualTo("log");
        assertThat(note.get("event").getAsString()).isEqualTo("task.approved");
        assertThat(note.get("text").getAsString()).contains("Approved by the user");
        assertThat(note.get("reply").isJsonNull()).isTrue();
    }

    @Test
    void theHistoryMarksWhatASummaryCoversAndCarriesThePicturesOfHerTools() throws Exception {
        ChatMessage old = new ChatMessage();
        old.setJoi(joi);
        old.setType(com.github.enerccio.joi.domain.collections.ChatMessageType.USER);
        old.setInput("Look at the page");
        old.setResponse("A recipe.");
        old.setSentAt(new java.util.Date(1_000_000L));
        old.setToolImages(ChatMessage.toJson(List.of("pic-1", "pic-2")));
        chatMessageService.save(old);
        ChatMessage recent = new ChatMessage();
        recent.setJoi(joi);
        recent.setType(com.github.enerccio.joi.domain.collections.ChatMessageType.USER);
        recent.setInput("And now?");
        recent.setResponse("Still a recipe.");
        recent.setSentAt(new java.util.Date(3_000_000L));
        chatMessageService.save(recent);
        com.github.enerccio.joi.domain.model.impl.Summary summary = new com.github.enerccio.joi.domain.model.impl.Summary();
        summary.setJoi(joi);
        summary.setSummaryType(com.github.enerccio.joi.domain.collections.SummaryType.DAY);
        summary.setCoverFrom(new java.util.Date(0));
        summary.setCoverTo(new java.util.Date(2_000_000L));
        summary.setSummary("A recipe was read.");
        summaryService.save(summary);

        Answer history = get("/api/v1/jois/" + joi.getUuid() + "/chat");
        valid("ChatHistory", history.body);
        JsonArray messages = history.json().getAsJsonArray("messages");
        assertThat(messages.size()).isEqualTo(2);
        JsonObject first = messages.get(0).getAsJsonObject();
        assertThat(first.get("summarized").getAsBoolean()).isTrue();
        assertThat(first.getAsJsonArray("toolImages").toString()).isEqualTo("[\"pic-1\",\"pic-2\"]");
        JsonObject second = messages.get(1).getAsJsonObject();
        assertThat(second.get("summarized") == null || second.get("summarized").isJsonNull()).isTrue();
        assertThat(second.get("toolImages") == null || second.get("toolImages").isJsonNull()).isTrue();
        // 1000 is the most one call gives
        assertThat(get("/api/v1/jois/" + joi.getUuid() + "/chat?limit=1000").status).isEqualTo(200);
        assertThat(get("/api/v1/jois/" + joi.getUuid() + "/chat?limit=1001").status).isEqualTo(400);
    }

    @Test
    void herTurnsSendOneCacheKeyPerUserModelAssistantAndAction() throws Exception {
        OpenAICompatible ai = createAI();
        joi.setChatModel(ai.getId());
        joi = joiService.save(joi);
        llm.reply("Hi.");
        llm.reply("Hello again.");
        call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\"}");
        call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Again\"}");
        List<String> keys = llm.getCompletionRequests().stream().map(r -> r.getHeader(InferenceSession.HEADER)).toList();
        assertThat(keys).hasSize(2).doesNotContainNull();
        // the same user, model, assistant and action: the same key, so the server's prompt cache is found again
        assertThat(keys.get(0)).isEqualTo(keys.get(1)).matches("[0-9a-f]{16,}");

        // another action, assistant or model is another key; the same four are the same again
        Joi second = joiService.create("Other");
        java.util.function.BiFunction<String, Joi, String> key = (action, of) -> {
            try (InferenceSession _ = JoiInference.open(action, of, ai)) {
                return inferenceServices.currentSessionId();
            }
        };
        String chat = key.apply(JoiInference.CHAT, joi);
        assertThat(chat).isNotNull().isEqualTo(key.apply(JoiInference.CHAT, joi));
        assertThat(key.apply(JoiInference.SUMMARIZE, joi)).isNotEqualTo(chat);
        assertThat(key.apply(JoiInference.TASK, joi)).isNotEqualTo(chat);
        assertThat(key.apply(JoiInference.CHAT, second)).isNotEqualTo(chat);
        try (InferenceSession _ = JoiInference.open(JoiInference.CHAT, joi, null)) {
            assertThat(inferenceServices.currentSessionId()).isNotEqualTo(chat);
        }
    }
}
