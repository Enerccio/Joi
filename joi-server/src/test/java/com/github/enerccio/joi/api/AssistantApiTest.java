package com.github.enerccio.joi.api;

import com.github.enerccio.joi.api.ApiFixtures.Answer;
import com.github.enerccio.joi.domain.events.CharacterEvent;
import com.github.enerccio.joi.domain.events.JoiEvents;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.service.*;
import com.github.enerccio.joi.domain.tools.ServerTool;
import com.github.enerccio.joi.tts.model.Actor;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static com.github.enerccio.joi.api.ApiFixtures.valid;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Joi's API without HTTP: every call of the core and the assistant, and what the assistant adds: her tasks and the tools approved ahead of time.
 * Every answer is checked against the schemas of joi-protocol. The auth, the assistants and the chat are the core's ({@code JoiApiTest} of joi-core).
 */
class AssistantApiTest extends PlatformTestBase {

    @Autowired
    private JoiApi api;
    @Autowired
    private ApiKeyService apiKeyService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private QueuedEventService queuedEventService;
    @Autowired
    private TtsService ttsService;
    @Autowired
    private WebTaskService webTaskService;

    private User user;
    private Joi joi;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        user = login();
        joi = joiService.create("Kairo");
        token = apiKeyService.create("test", Set.of(ApiScope.READ, ApiScope.WRITE), null).token();
    }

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

    @Test
    void theVersionIsJoisAndNotDev() throws Exception {
        Answer answer = call("GET", "/api/v1", null, null);
        assertThat(answer.json().get("version").getAsString()).isEqualTo(BuildInfo.current().getVersion()).isNotEqualTo(BuildInfo.UNKNOWN_VERSION);
    }

    /**
     * Which calls there are, of the core and of the assistant, with the fields they answer, and what every other one is told ({@code api-routes.txt}):
     * for a key that may read and write, for one that only reads, and without credentials.
     */
    @Test
    void everyCallIsAnsweredByItsRouteOrIsNotFound() throws Exception {
        String readOnly = apiKeyService.create("reader", Set.of(ApiScope.READ), null).token();
        List<String> calls = List.of("GET /me", "get /me/", "POST /me", "GET /jois", "POST /jois", "GET /jois/", "GET /jois/nobody", "DELETE HER",
                "GET HER/chat", "GET /jois/nobody/chat", "PUT HER/chat", "POST HER/chat", "GET HER/images", "POST /jois/nobody/images", "GET /images/none",
                "GET /images", "GET HER/body", "GET /jois/nobody/body", "GET /models/none/joim", "GET /models/none", "GET /bodies/none/joia", "GET /bodies/none/joim",
                "GET HER/tasks", "GET /jois/nobody/tasks", "GET HER/tasks?status=lost", "POST HER/tasks", "GET HER/tasks/none", "POST HER/tasks/none", "GET /jois/nobody/tasks/none",
                "POST HER/tasks/none/approve", "GET HER/tasks/none/approve", "POST /jois/nobody/tasks/none/approve",
                "GET HER/auto-approved", "GET /jois/nobody/auto-approved", "PUT HER/auto-approved", "PUT HER/auto-approved/no_tool", "DELETE HER/auto-approved/no_tool",
                "DELETE /jois/nobody/auto-approved/web_search", "POST HER/auto-approved/web_search", "GET HER/auto-approved/web_search",
                "GET HER/offers", "GET HER/offers/none", "GET /jois/nobody/offers/none", "POST HER/offers/none",
                "GET /hooks", "GET /hooks/", "GET /hooks/ext", "POST /hooks/ext/name/HER", "POST /hooks/ext/name/her/more",
                "GET /admin", "GET /admin/update", "GET /nothing", "GET HER/nothing", "GET HER/chat/more");
        try (var expected = getClass().getResourceAsStream("api-routes.txt")) {
            assertThat(ApiFixtures.answers(api, joi, calls, "Bearer " + token, "Bearer " + readOnly, null))
                    .isEqualTo(new String(expected.readAllBytes(), StandardCharsets.UTF_8).strip());
        }
    }

    @Test
    void aNewVoiceIsAnEventWithItsDescription() throws Exception {
        Actor actor = new Actor();
        actor.setName("Hectus");
        actor.setVoice("predefined:Hectus.wav");
        actor.setDescription("low and warm, a little husky");
        ttsService.saveActor(actor);
        useModel();
        llm.reply("Hi.");
        call("POST", "/api/v1/jois/" + joi.getUuid() + "/chat", "Bearer " + token, "{\"text\": \"Hi\"}");
        // the chat stored her mood of the day
        joi = joiService.find(joi.getId());

        JoiService.Persona before = joiService.persona(joi);
        joi.setVoiceActor(actor.getId());
        List<CharacterEvent> events = joiService.saveAbout(joi, before);
        assertThat(events).extracting(CharacterEvent::getKind).containsExactly(JoiEvents.VOICE_CHANGED);
        assertThat(events.getFirst().getText()).contains("Hectus").contains("low and warm, a little husky");
        assertThat(queuedEventService.findWaiting(joi)).hasSize(1);
    }

    // ----------------------------------------------------------------------------------------------------------------
    // her tasks
    // ----------------------------------------------------------------------------------------------------------------

    /** A page task of hers that waits for the user's answer (nothing is set, so the tool asks); the address is refused, no network. */
    private JoiTask waitingTask(Joi of) throws Exception {
        return webTaskService.submit(of, ServerTool.FETCH_PAGE, "What does it say?", "http://127.0.0.1:1/page", "call-1");
    }

    private String tasks(Joi of) {
        return "/api/v1/jois/" + of.getUuid() + "/tasks";
    }

    private Answer post(String path, String body) throws IOException {
        return call("POST", path, "Bearer " + token, body);
    }

    @Test
    void herTasksAreListedWithTheirStatusAndOneWithItsTranscript() throws Exception {
        JoiTask task = waitingTask(joi);
        Answer list = get(tasks(joi));
        assertThat(list.status).isEqualTo(200);
        valid("TaskList", list.body);
        JsonObject first = list.json().getAsJsonArray("tasks").get(0).getAsJsonObject();
        assertThat(first.get("id").getAsString()).isEqualTo(task.getUuid());
        assertThat(first.get("status").getAsString()).isEqualTo("waiting");
        assertThat(first.get("tool").getAsString()).isEqualTo("fetch_page");
        assertThat(first.get("toolDescription").getAsString()).isEqualTo(ServerTool.FETCH_PAGE.description());
        assertThat(first.get("url").getAsString()).isEqualTo("http://127.0.0.1:1/page");
        assertThat(first.get("steps").isJsonNull()).isTrue();

        assertThat(get(tasks(joi) + "?status=waiting").json().getAsJsonArray("tasks")).hasSize(1);
        assertThat(get(tasks(joi) + "?status=done").json().getAsJsonArray("tasks")).isEmpty();
        Answer bad = get(tasks(joi) + "?status=sleeping");
        assertThat(bad.status).isEqualTo(400);
        valid("ApiError", bad.body);

        Answer one = get(tasks(joi) + "/" + task.getUuid());
        assertThat(one.status).isEqualTo(200);
        valid("TaskInfo", one.body);
        assertThat(one.json().getAsJsonArray("steps")).isEmpty();
    }

    @Test
    void aTaskOfAnotherAssistantOrUserIsNotFound() throws Exception {
        JoiTask task = waitingTask(joi);
        Joi second = joiService.create("Other");
        assertThat(get(tasks(second) + "/" + task.getUuid()).status).isEqualTo(404);
        assertThat(post(tasks(second) + "/" + task.getUuid() + "/cancel", null).status).isEqualTo(404);
        assertThat(get(tasks(joi) + "/nope").status).isEqualTo(404);

        User other = createUser();
        loginAs(other);
        String otherToken = apiKeyService.create("other", Set.of(ApiScope.READ, ApiScope.WRITE), null).token();
        for (String path : List.of(tasks(joi) + "/" + task.getUuid(), tasks(joi))) {
            assertThat(call("GET", path, "Bearer " + otherToken, null).status).isEqualTo(404);
        }
        assertThat(call("POST", tasks(joi) + "/" + task.getUuid() + "/approve", "Bearer " + otherToken, null).status).isEqualTo(404);
        loginAs(user);
        assertThat(get(tasks(joi) + "/" + task.getUuid()).json().get("status").getAsString()).isEqualTo("waiting");
    }

    @Test
    void theUserDeniesATaskThatWaitsWithAReasonAndItCannotBeAnsweredTwice() throws Exception {
        JoiTask task = waitingTask(joi);
        Answer denied = post(tasks(joi) + "/" + task.getUuid() + "/deny", "{\"reason\": \"Not now, please\"}");
        assertThat(denied.status).isEqualTo(200);
        valid("TaskInfo", denied.body);
        assertThat(denied.json().get("status").getAsString()).isEqualTo("cancelled");
        assertThat(denied.json().get("error").getAsString()).isEqualTo("Not now, please");
        assertThat(denied.json().get("finished").isJsonNull()).isFalse();

        for (String action : List.of("deny", "approve", "cancel")) {
            Answer again = post(tasks(joi) + "/" + task.getUuid() + "/" + action, null);
            assertThat(again.status).as(action).isEqualTo(409);
            valid("ApiError", again.body);
            assertThat(again.json().get("code").getAsString()).isEqualTo("conflict");
        }
        assertThat(post(tasks(joi) + "/" + task.getUuid() + "/explode", null).status).isEqualTo(404);
    }

    @Test
    void aDenialWithoutABodyHasNoReasonAndATaskThatWaitsCanBeCancelled() throws Exception {
        JoiTask first = waitingTask(joi);
        Answer denied = post(tasks(joi) + "/" + first.getUuid() + "/deny", null);
        assertThat(denied.status).isEqualTo(200);
        assertThat(denied.json().get("error").isJsonNull()).isTrue();

        JoiTask second = webTaskService.submit(joi, ServerTool.FETCH_PAGE, "Again", "http://127.0.0.1:1/other", "call-2");
        Answer cancelled = post(tasks(joi) + "/" + second.getUuid() + "/cancel", null);
        assertThat(cancelled.status).isEqualTo(200);
        valid("TaskInfo", cancelled.body);
        assertThat(cancelled.json().get("status").getAsString()).isEqualTo("cancelled");
    }

    @Test
    void anApprovedTaskRunsAndItsTranscriptIsThere() throws Exception {
        useModel();
        JoiTask task = waitingTask(joi);
        Answer approved = post(tasks(joi) + "/" + task.getUuid() + "/approve", null);
        assertThat(approved.status).isEqualTo(200);
        valid("TaskInfo", approved.body);
        assertThat(approved.json().get("status").getAsString()).isNotEqualTo("waiting");

        long until = System.currentTimeMillis() + 30_000;
        Answer one;
        do {
            Thread.sleep(50);
            one = get(tasks(joi) + "/" + task.getUuid());
        } while (!List.of("done", "failed", "cancelled").contains(one.json().get("status").getAsString()) && System.currentTimeMillis() < until);
        valid("TaskInfo", one.body);
        assertThat(one.json().get("status").getAsString()).isIn("done", "failed");
        assertThat(one.json().get("finished").isJsonNull()).isFalse();
    }

    @Test
    void approvingWithAlwaysApprovesTheToolAheadOfTimeAndTheOthersThatWait() throws Exception {
        useModel();
        JoiTask first = waitingTask(joi);
        JoiTask second = webTaskService.submit(joi, ServerTool.FETCH_PAGE, "And this?", "http://127.0.0.1:1/other", "call-2");
        assertThat(webTaskService.autoApproves(joi, ServerTool.FETCH_PAGE)).isFalse();

        // without a body (or with false) it is this task only
        Answer once = post(tasks(joi) + "/" + first.getUuid() + "/approve", "{\"always\": false}");
        assertThat(once.status).isEqualTo(200);
        assertThat(webTaskService.autoApproves(joi, ServerTool.FETCH_PAGE)).isFalse();
        assertThat(get(tasks(joi) + "/" + second.getUuid()).json().get("status").getAsString()).isEqualTo("waiting");

        Answer always = post(tasks(joi) + "/" + second.getUuid() + "/approve", "{\"always\": true}");
        assertThat(always.status).isEqualTo(200);
        valid("TaskInfo", always.body);
        assertThat(always.json().get("status").getAsString()).isNotEqualTo("waiting");
        assertThat(webTaskService.autoApproves(joi, ServerTool.FETCH_PAGE)).isTrue();
        // the tool is approved from now on: the next task does not wait
        JoiTask third = webTaskService.submit(joi, ServerTool.FETCH_PAGE, "Later", "http://127.0.0.1:1/later", "call-3");
        assertThat(third.getStatus()).isNotEqualTo(com.github.enerccio.joi.domain.collections.JoiTaskStatus.WAITING);
        // a task that does not wait is not answered again, even with always
        assertThat(post(tasks(joi) + "/" + first.getUuid() + "/approve", "{\"always\": true}").status).isEqualTo(409);
    }

    @Test
    void theToolsApprovedAheadOfTimeAreListedSetAndTakenBackAndEachSaysSoInTheConversation() throws Exception {
        String path = "/api/v1/jois/" + joi.getUuid() + "/auto-approved";
        Answer none = get(path);
        assertThat(none.status).isEqualTo(200);
        valid("AutoApprovalList", none.body);
        assertThat(none.json().getAsJsonArray("tools")).isEmpty();

        Answer on = call("PUT", path + "/web_search", "Bearer " + token, null);
        assertThat(on.status).isEqualTo(200);
        valid("AutoApprovalList", on.body);
        assertThat(on.json().getAsJsonArray("tools")).hasSize(1);
        var approved = on.json().getAsJsonArray("tools").get(0).getAsJsonObject();
        assertThat(approved.get("tool").getAsString()).isEqualTo("web_search");
        assertThat(approved.get("description").getAsString()).isNotBlank();
        assertThat(webTaskService.autoApproves(joi, ServerTool.WEB_SEARCH)).isTrue();
        // again is as it was
        assertThat(call("PUT", path + "/web_search", "Bearer " + token, null).json().getAsJsonArray("tools")).hasSize(1);

        Answer off = call("DELETE", path + "/web_search", "Bearer " + token, null);
        assertThat(off.status).isEqualTo(200);
        assertThat(off.json().getAsJsonArray("tools")).isEmpty();
        assertThat(webTaskService.autoApproves(joi, ServerTool.WEB_SEARCH)).isFalse();
        assertThat(call("DELETE", path + "/web_search", "Bearer " + token, null).status).isEqualTo(200);

        assertThat(call("PUT", path + "/no_such_tool", "Bearer " + token, null).status).isEqualTo(404);
        assertThat(call("GET", path, null, null).status).isEqualTo(401);
        // once set and once taken back: two notes (the repeats wrote none)
        assertThat(get("/api/v1/jois/" + joi.getUuid() + "/chat?limit=10").body).contains("task.standing_approval\"")
                .contains("task.standing_approval_removed");
    }
}
