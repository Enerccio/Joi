package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.chat.PrivacyNotes;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.joi.domain.collections.MemoryImportance;
import com.github.enerccio.joi.domain.collections.SummaryType;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.domain.components.TextModelTypes;
import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Memory;
import com.github.enerccio.joi.domain.model.impl.Summary;
import com.github.enerccio.joi.domain.service.impl.PrivacyServiceImpl;
import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.summary.SummaryDays;
import com.github.enerccio.joi.domain.summary.SummaryDays.Span;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMRequest;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Privacy mode end to end, with the fake model: the switch (the user's, hers), her turns on the private model, what an external model
 * gets of private messages and memories (notes, nothing), the summaries written twice (the full text by the private model, the public one
 * by the summary model without the private messages), and the user's edit of both texts.
 */
class PrivacyTest extends PlatformTestBase {

    private static final String PRIVATE_MODEL = "private-model";

    @Autowired
    private PrivacyService privacy;
    @Autowired
    private SummarizerService summarizer;
    @Autowired
    private SummaryService summaries;
    @Autowired
    private ChatMessageService chatMessages;
    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private MemoryService memories;
    @Autowired
    private AIService aiService;
    @Autowired
    private ChatImageService chatImages;
    @Autowired
    private JoiWorkspaceService workspace;
    @Autowired
    private PersonaService personaService;
    @Autowired
    private com.github.enerccio.llm.commons.domain.service.SettingService settingService;
    @Autowired
    private BodyService bodies;
    @Autowired
    private AnimationPackService packs;
    @Autowired
    private StanceService stances;

    private final SummaryDays days = new SummaryDays(LocalTime.parse(JoiDefaults.DAY_BOUNDARY), AppClock.INSTANCE.getZone());
    private Joi joi;
    private AI external;

    @BeforeEach
    void setUp() throws Exception {
        login();
        external = createAI();
        joi = joiService.create("Mira");
        joi.setChatModel(external.getId());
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

    private ChatMessage message(Instant at, String input, String response, boolean secret) throws Exception {
        ChatMessage message = new ChatMessage();
        message.setJoi(joi);
        message.setType(ChatMessageType.USER);
        message.setSentAt(Date.from(at));
        message.setInput(input);
        message.setResponse(response);
        message.setPrivateMode(secret);
        return chatMessages.save(message);
    }

    private static Instant ago(Duration duration) {
        return AppClock.now().toInstant().minus(duration);
    }

    private <T> T await(Callable<T> found, String what) throws Exception {
        long until = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < until) {
            T value = found.call();
            if (value != null) {
                return value;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Waited for " + what);
    }

    private String state() throws Exception {
        return summaries.findAllOf(joi).stream().map(s -> s.getId() + ":" + s.isPartial() + ":" + s.getCoverTo().getTime())
                .collect(Collectors.joining(",")) + "/" + llm.getCompletionRequests().size();
    }

    private void settle() throws Exception {
        for (int round = 0; round < 10; round++) {
            String before = state();
            summarizer.check(joi);
            await(() -> summarizer.jobs(joi).isEmpty() ? Boolean.TRUE : null, "the summary jobs to end");
            if (before.equals(state())) {
                return;
            }
        }
        throw new AssertionError("The summaries never settled");
    }

    // ----------------------------------------------------------------------------------------------------------------

    @Test
    void privacyModeNeedsAPrivateChatModel() throws Exception {
        assertThatThrownBy(() -> privacy.set(joi, true, PrivacyService.By.USER, null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("private chat model");
        assertThat(joiService.find(joi.getId()).isPrivacyMode()).isFalse();
    }

    @Test
    void inPrivacyModeHerTurnsRunOnThePrivateModelAndAreKeptPrivate() throws Exception {
        privateModel();
        assertThat(privacy.set(joi, true, PrivacyService.By.USER, null)).isTrue();
        assertThat(privacy.set(joi, true, PrivacyService.By.USER, null)).isFalse();
        assertThat(joiService.find(joi.getId()).isPrivacyMode()).isTrue();
        // the switch is a note in the conversation
        assertThat(chatMessages.findLatest(joi, 10)).anyMatch(m -> PrivacyServiceImpl.ENTERED.equals(m.getEventKind()));

        llm.enqueue(MockLLMResponse.text("Our secret."));
        ChatService.Result result = chat("A secret plan");

        assertThat(llm.getCompletionRequests().getLast().getModel()).isEqualTo(PRIVATE_MODEL);
        assertThat(llm.getCompletionRequests().getLast().getMessages("system").getFirst()).contains("Privacy mode is on");
        ChatMessage stored = chatMessages.find(result.message().getId());
        assertThat(stored.isPrivateMode()).isTrue();
        assertThat(stored.getExternalModel()).isFalse();
    }

    @Test
    void anExternalModelGetsNotesInPlaceOfThePrivateMessagesAndNoPrivateMemory() throws Exception {
        privateModel();
        message(ago(Duration.ofMinutes(3)), "Hello", "Hi.", false);
        message(ago(Duration.ofMinutes(2)), "My secret diagnosis", "I'll keep it.", true);
        message(ago(Duration.ofMinutes(1)), "The weather?", "Sunny.", false);
        memories.remember(joi, null, "The secret diagnosis.", "weather", MemoryImportance.MEDIUM, true);
        memories.remember(joi, null, "Likes sunny weather.", "weather", MemoryImportance.MEDIUM, false);
        llm.enqueue(MockLLMResponse.text("Yes."));

        chat("Tell me about the weather");

        MockLLMRequest request = llm.getCompletionRequests().getLast();
        assertThat(request.getModel()).isNotEqualTo(PRIVATE_MODEL);
        String prompt = request.getPromptText();
        assertThat(prompt).doesNotContain("diagnosis").doesNotContain("I'll keep it.")
                .contains("privacy mode was turned on").contains("privacy mode was turned off")
                .contains("The weather?").contains("Likes sunny weather.");
    }

    @Test
    void aPrivateAnimationIsHersOnlyInPrivacyModeAndItsStanceEndsWithIt() throws Exception {
        bodies.create(joi, "Street");
        AnimationPack wave = new AnimationPack();
        wave.setName("Wave");
        wave.setDescription("You wave hello.");
        packs.save(wave);
        AnimationPack kiss = new AnimationPack();
        kiss.setName("Kiss");
        kiss.setDescription("You blow a kiss.");
        kiss.setPrivateOnly(true);
        kiss = packs.save(kiss);

        llm.enqueue(MockLLMResponse.text("Hi."));
        chat("Hello");
        assertThat(llm.getCompletionRequests().getLast().getRawBody()).contains("You wave hello.").doesNotContain("Kiss");

        privateModel();
        privacy.set(joi, true, PrivacyService.By.USER, null);
        llm.enqueue(MockLLMResponse.toolCall("set_stance", "{\"animation\":\"Kiss\",\"reason\":\"asked to\"}"), MockLLMResponse.text("Mwah."));
        chat("Kiss me");
        var requests = llm.getCompletionRequests();
        assertThat(requests.get(requests.size() - 2).getRawBody()).contains("You blow a kiss.");
        assertThat(stances.current(joi).getUuid()).isEqualTo(kiss.getUuid());
        assertThat(bodies.prompt(joiService.find(joi.getId()), null, null, true)).contains("You hold the stance \"Kiss\" now");
        assertThat(bodies.prompt(joiService.find(joi.getId()))).doesNotContain("Kiss");

        // privacy mode off: the private stance ends, and outside privacy mode the ledger does not name it
        privacy.set(joi, false, PrivacyService.By.USER, null);
        assertThat(stances.current(joi)).isNull();
        assertThat(joiService.find(joi.getId()).stanceLedger().entries()).first()
                .satisfies(entry -> assertThat(entry.endedWhy()).isEqualTo("privacy mode was turned off"));
        assertThat(bodies.prompt(joiService.find(joi.getId()))).doesNotContain("Kiss");
        assertThat(bodies.prompt(joiService.find(joi.getId()), null, null, true)).contains("\"Kiss\" (");

        // a public stance stays when the mode goes off
        stances.take(joi, wave, null);
        privacy.set(joi, true, PrivacyService.By.USER, null);
        privacy.set(joi, false, PrivacyService.By.USER, null);
        assertThat(stances.current(joi).getUuid()).isEqualTo(wave.getUuid());
    }

    @Test
    void eachRoleHasAPrivateModelChosenOrFoundAlongTheChain() throws Exception {
        AI first = privateModel();
        OpenAICompatible chosen = createAI();
        chosen.setModel("chosen-model");
        chosen.setModelName("chosen-model");
        TextModelTypes.set(chosen, Set.of(TextLLMType.CHAT, TextLLMType.SUMMARY));
        PrivateModel.set(chosen, true);
        AI picked = aiService.save(chosen);
        // nothing chosen: the first private model marked for the role, and the roles fall back as they do outside privacy mode
        assertThat(privacy.privateRole(joi, TextLLMType.CHAT)).isEqualTo(first);
        assertThat(privacy.privateRole(joi, TextLLMType.DEEP_REASONING)).isEqualTo(first);
        assertThat(privacy.privateRole(joi, TextLLMType.SUMMARY)).isEqualTo(picked);

        // the user's choice, then hers
        var setting = personaService.getUserSetting();
        setting.setPrivateChatModel(picked.getId());
        settingService.save(setting);
        assertThat(privacy.privateChatModel(joi)).isEqualTo(picked);
        joi = joiService.find(joi.getId());
        joi.setPrivateChatModel(first.getId());
        joi = joiService.save(joi);
        assertThat(privacy.privateChatModel(joi)).isEqualTo(first);
        llm.enqueue(MockLLMResponse.text("Ours."));
        privacy.set(joi, true, PrivacyService.By.USER, null);
        chat("A secret");
        assertThat(llm.getCompletionRequests().getLast().getModel()).isEqualTo(PRIVATE_MODEL);

        // a choice that lost its mark is skipped: never an external model in privacy mode
        PrivateModel.set(first, false);
        aiService.save(first);
        assertThat(privacy.privateChatModel(joi)).isEqualTo(picked);
        // the summary's full text: the chosen private summary model first
        setting = personaService.getUserSetting();
        setting.setPrivateSummaryModel(picked.getId());
        settingService.save(setting);
        assertThat(privacy.privateModel(joi, null)).isEqualTo(picked);
    }

    @Test
    void aPrivateTurnGetsEverything() throws Exception {
        AI local = privateModel();
        joi.setChatModel(local.getId());
        joi = joiService.save(joi);
        message(ago(Duration.ofMinutes(2)), "My secret diagnosis", "I'll keep it.", true);
        memories.remember(joi, null, "The secret diagnosis.", "weather", MemoryImportance.MEDIUM, true);
        privacy.set(joi, true, PrivacyService.By.USER, null);
        llm.enqueue(MockLLMResponse.text("Yes."));

        chat("Tell me about the weather");

        String prompt = llm.getCompletionRequests().getLast().getPromptText();
        assertThat(prompt).contains("My secret diagnosis").contains("The secret diagnosis.");
    }

    @Test
    void aPrivateModelWithPrivacyModeOffGetsOnlyWhatIsPublic() throws Exception {
        // her reply is public then: what she read of the private things would reach an external model later
        AI local = privateModel();
        joi.setChatModel(local.getId());
        joi = joiService.save(joi);
        message(ago(Duration.ofMinutes(2)), "My secret diagnosis", "I'll keep it.", true);
        memories.remember(joi, null, "The secret diagnosis.", "weather", MemoryImportance.MEDIUM, true);
        memories.remember(joi, null, "Likes sunny weather.", "weather", MemoryImportance.MEDIUM, false);
        llm.enqueue(MockLLMResponse.toolCall("recall", "{\"query\":\"weather\"}"), MockLLMResponse.text("Yes."));

        chat("Tell me about the weather");

        var requests = llm.getCompletionRequests();
        assertThat(requests.getLast().getModel()).isEqualTo(PRIVATE_MODEL);
        String prompt = requests.get(requests.size() - 2).getPromptText();
        assertThat(prompt).doesNotContain("My secret diagnosis").doesNotContain("The secret diagnosis.")
                .contains("privacy mode was turned on").contains("Likes sunny weather.");
        assertThat(requests.getLast().getLastMessage().content()).doesNotContain("The secret diagnosis.");
    }

    @Test
    void herFunctionTurnsPrivacyModeOnAndWhatSheWritesDownThenIsPrivate() throws Exception {
        privateModel();
        llm.enqueue(MockLLMResponse.toolCall("set_privacy_mode", "{\"on\":true}"), MockLLMResponse.text("Private now."));
        chat("Let's go private");
        assertThat(joiService.find(joi.getId()).isPrivacyMode()).isTrue();

        llm.enqueue(MockLLMResponse.toolCall("remember", "{\"text\":\"Has a secret.\",\"keywords\":\"secret\"}"), MockLLMResponse.text("Noted."));
        chat("Remember my secret");
        Memory written = memories.findAll(joi).stream().filter(m -> "Has a secret.".equals(m.getText())).findFirst().orElseThrow();
        assertThat(written.isPrivateMode()).isTrue();
        // one the user adds in privacy mode is private too
        assertThat(memories.create(joiService.find(joi.getId())).isPrivateMode()).isTrue();

        llm.enqueue(MockLLMResponse.toolCall("set_privacy_mode", "{\"on\":false}"), MockLLMResponse.text("Back."));
        chat("Privacy off");
        assertThat(joiService.find(joi.getId()).isPrivacyMode()).isFalse();
        assertThat(chatMessages.findLatest(joi, 20)).anyMatch(m -> PrivacyServiceImpl.LEFT.equals(m.getEventKind()));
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

    /** Where two prompts first differ, and how much of the first one that keeps, for the message of a failed check. */
    private static String firstDifference(MockLLMRequest before, MockLLMRequest after) {
        var a = before.getMessages();
        var b = after.getMessages();
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            if (!a.get(i).equals(b.get(i))) {
                String x = a.get(i).content();
                String y = b.get(i).content();
                int at = 0;
                while (at < Math.min(x.length(), y.length()) && x.charAt(at) == y.charAt(at)) {
                    at++;
                }
                return "message " + i + " of " + a.size() + " (" + a.get(i).role() + ") at char " + at + ":\n  before: "
                        + x.substring(Math.max(0, at - 80), Math.min(x.length(), at + 120)) + "\n  after:  "
                        + y.substring(Math.max(0, at - 80), Math.min(y.length(), at + 120));
            }
        }
        return null;
    }

    @Test
    void theNextTurnStartsAsTheLastOneDidOnAPrivateModelWithPrivacyModeOff() throws Exception {
        AI local = privateModel();
        joi.setChatModel(local.getId());
        joi = joiService.save(joi);
        message(ago(Duration.ofMinutes(30)), "Hello", "Hi.", false);
        message(ago(Duration.ofMinutes(20)), "My secret diagnosis", "I'll keep it.", true);
        message(ago(Duration.ofMinutes(19)), "More of it", "Kept.", true);
        message(ago(Duration.ofMinutes(10)), "The weather?", "Sunny.", false);
        memories.remember(joi, null, "The secret diagnosis.", "weather", MemoryImportance.IMPORTANT, true);
        memories.remember(joi, null, "Likes sunny weather.", "weather", MemoryImportance.IMPORTANT, false);

        List<MockLLMRequest> turns = new java.util.ArrayList<>();
        for (String said : List.of("One", "Two", "Three", "Four")) {
            llm.enqueue(MockLLMResponse.text("Reply to " + said + "."));
            chat(said);
            turns.add(llm.getCompletionRequests().getLast());
        }
        for (int i = 1; i < turns.size(); i++) {
            var before = turns.get(i - 1).getMessages();
            var after = turns.get(i).getMessages();
            // all of the last prompt but its last message (the words said then, with what was recalled for them) starts the next one
            assertThat(after.subList(0, before.size() - 1)).as("turn %d against turn %d: %s", i + 1, i, firstDifference(turns.get(i - 1), turns.get(i)))
                    .isEqualTo(before.subList(0, before.size() - 1));
        }
    }

    @Test
    void inPrivacyModeTheNextTurnStartsAsTheLastOneDidAndTheTimesAreOfTheSwitch() throws Exception {
        privateModel();
        message(ago(Duration.ofMinutes(30)), "Hello", "Hi.", false);
        message(ago(Duration.ofMinutes(20)), "My secret diagnosis", "I'll keep it.", true);
        message(ago(Duration.ofMinutes(10)), "The weather?", "Sunny.", false);
        privacy.set(joi, true, PrivacyService.By.USER, null);
        String since = PrivacyNotes.moment(joiService.find(joi.getId()).getPrivacySince().toInstant());

        List<MockLLMRequest> turns = new java.util.ArrayList<>();
        for (String said : List.of("One", "Two", "Three")) {
            llm.enqueue(MockLLMResponse.text("Reply to " + said + "."));
            chat(said);
            turns.add(llm.getCompletionRequests().getLast());
        }
        assertThat(turns.getFirst().getMessages("system").getFirst()).contains("Privacy mode is on (since " + since + ")");
        for (int i = 1; i < turns.size(); i++) {
            var before = turns.get(i - 1).getMessages();
            var after = turns.get(i).getMessages();
            assertThat(after.subList(0, before.size() - 1)).as("turn %d against turn %d: %s", i + 1, i, firstDifference(turns.get(i - 1), turns.get(i)))
                    .isEqualTo(before.subList(0, before.size() - 1));
        }
    }

    @Test
    void theNotesSayWhenPrivacyModeWasSwitchedNotTheTimeOfTheTurn() throws Exception {
        privateModel();
        Instant entered = ago(Duration.ofHours(3));
        message(entered, "My secret diagnosis", "I'll keep it.", true);
        message(ago(Duration.ofHours(2)), "The weather?", "Sunny.", false);
        llm.enqueue(MockLLMResponse.text("Yes."));

        chat("Hi");

        assertThat(llm.getCompletionRequests().getLast().getPromptText()).contains("[" + PrivacyNotes.moment(entered) + ": privacy mode was turned on.");
    }

    @Test
    void aSummaryOfPrivateMessagesHasAFullTextByThePrivateModelAndAPublicOneWithoutThem() throws Exception {
        AI local = privateModel();
        message(ago(Duration.ofMinutes(190)), "Plan for Friday?", "A dentist at ten.", false);
        message(ago(Duration.ofMinutes(185)), "My secret diagnosis", "I'll keep it.", true);
        message(ago(Duration.ofMinutes(180)), "And Saturday?", "A hike.", false);
        llm.enqueue(MockLLMResponse.text("Full: dentist, the diagnosis, a hike."), MockLLMResponse.text("Public: dentist and a hike."));

        settle();

        Summary made = summaries.findAllOf(joi).getFirst();
        assertThat(made.getFullSummary()).isEqualTo("Full: dentist, the diagnosis, a hike.");
        assertThat(made.getFullModelUsed()).isEqualTo(local.getName());
        assertThat(made.getSummary()).isEqualTo("Public: dentist and a hike.");
        assertThat(made.isPrivateMode()).isTrue();
        List<MockLLMRequest> requests = llm.getCompletionRequests();
        assertThat(requests.get(0).getModel()).isEqualTo(PRIVATE_MODEL);
        assertThat(requests.get(0).getPromptText()).contains("My secret diagnosis");
        assertThat(requests.get(1).getModel()).isNotEqualTo(PRIVATE_MODEL);
        assertThat(requests.get(1).getPromptText()).doesNotContain("diagnosis").contains("privacy mode was turned on")
                .contains("privacy mode was turned off").contains("Plan for Friday?").contains("And Saturday?");
        // her prompt shows the text for its model
        assertThat(summarizer.prompt(joi, false)).contains("Public: dentist and a hike.").doesNotContain("diagnosis");
        assertThat(summarizer.prompt(joi, true)).contains("Full: dentist, the diagnosis, a hike.");
    }

    @Test
    void aSummaryOfOnlyPrivateMessagesIsTheNotesInPublic() throws Exception {
        privateModel();
        message(ago(Duration.ofMinutes(190)), "My secret diagnosis", "I'll keep it.", true);
        llm.enqueue(MockLLMResponse.text("Full: the diagnosis."));

        settle();

        Summary made = summaries.findAllOf(joi).getFirst();
        assertThat(made.getFullSummary()).isEqualTo("Full: the diagnosis.");
        assertThat(made.getSummary()).contains("privacy mode was turned on").contains("privacy mode was turned off").doesNotContain("diagnosis");
        // the public model was not asked
        assertThat(llm.getCompletionRequests()).hasSize(1);
    }

    @Test
    void aRollUpOfSummariesWithFullTextsIsWrittenTwice() throws Exception {
        privateModel();
        Span day = days.spanOf(SummaryType.DAY, ago(Duration.ofDays(3)));
        Summary morning = new Summary();
        morning.setJoi(joi);
        morning.setSummaryType(SummaryType.DAY);
        morning.setCoverFrom(Date.from(day.from().plus(Duration.ofHours(3))));
        morning.setCoverTo(Date.from(day.from().plus(Duration.ofHours(4))));
        morning.setPartial(true);
        morning.setSummary("Morning: [privacy mode was on].");
        morning.setFullSummary("Morning: the diagnosis.");
        morning.setPrivateMode(true);
        summaries.save(morning);
        Summary evening = new Summary();
        evening.setJoi(joi);
        evening.setSummaryType(SummaryType.DAY);
        evening.setCoverFrom(Date.from(day.from().plus(Duration.ofHours(14))));
        evening.setCoverTo(Date.from(day.from().plus(Duration.ofHours(15))));
        evening.setPartial(true);
        evening.setSummary("Evening: a walk.");
        summaries.save(evening);
        llm.enqueue(MockLLMResponse.text("Day full."), MockLLMResponse.text("Day public."));

        settle();

        Summary merged = summaries.findAllOf(joi).getFirst();
        assertThat(merged.getFullSummary()).isEqualTo("Day full.");
        assertThat(merged.getSummary()).isEqualTo("Day public.");
        List<MockLLMRequest> requests = llm.getCompletionRequests();
        assertThat(requests.get(0).getModel()).isEqualTo(PRIVATE_MODEL);
        assertThat(requests.get(0).getPromptText()).contains("Morning: the diagnosis.").contains("Evening: a walk.");
        assertThat(requests.get(1).getPromptText()).contains("Morning: [privacy mode was on].").doesNotContain("diagnosis");
    }

    @Test
    void aDayWithPrivateMessagesIsSplitForAPrivateModelWithAShorterContext() throws Exception {
        // the summary model reads a million tokens, the private one 4000: 2000 at once, two of these messages
        external.setMaxContext(1_000_000);
        external = aiService.save(external);
        AI local = privateModel();
        local.setMaxContext(4000);
        aiService.save(local);
        String words = " " + "w".repeat(3000);
        message(ago(Duration.ofMinutes(190)), "Secret A" + words, "ok", true);
        message(ago(Duration.ofMinutes(189)), "Public B" + words, "ok", false);
        message(ago(Duration.ofMinutes(188)), "Secret C" + words, "ok", true);
        message(ago(Duration.ofMinutes(187)), "Public D" + words, "ok", false);
        llm.enqueue(MockLLMResponse.text("Full 1."), MockLLMResponse.text("Public 1."), MockLLMResponse.text("Full 2."),
                MockLLMResponse.text("Public 2."));

        settle();

        assertThat(summaries.findAllOf(joi)).hasSize(2).allSatisfy(s -> assertThat(s.getFullSummary()).startsWith("Full"));
        List<MockLLMRequest> secret = llm.getCompletionRequests().stream().filter(r -> PRIVATE_MODEL.equals(r.getModel())).toList();
        assertThat(secret).hasSize(2);
        assertThat(secret.get(0).getPromptText()).contains("Secret A").doesNotContain("Secret C");
        assertThat(secret.get(1).getPromptText()).contains("Secret C").doesNotContain("Secret A");
    }

    @Test
    void aRollUpTooLongForThePrivateModelIsPutTogetherInParts() throws Exception {
        external.setMaxContext(1_000_000);
        external = aiService.save(external);
        AI local = privateModel();
        // 3000 tokens at once: two of the full texts (1000 tokens each) and the prompt, not three
        local.setMaxContext(6000);
        aiService.save(local);
        Span day = days.spanOf(SummaryType.DAY, ago(Duration.ofDays(3)));
        String words = " " + "w".repeat(4000);
        int hour = 3;
        for (String name : List.of("Morning", "Noon", "Evening")) {
            Summary part = new Summary();
            part.setJoi(joi);
            part.setSummaryType(SummaryType.DAY);
            part.setCoverFrom(Date.from(day.from().plus(Duration.ofHours(hour))));
            part.setCoverTo(Date.from(day.from().plus(Duration.ofHours(hour + 1))));
            part.setPartial(true);
            part.setSummary(name + " in public.");
            part.setFullSummary(name + " in full." + words);
            part.setPrivateMode(true);
            summaries.save(part);
            hour += 5;
        }
        llm.enqueue(MockLLMResponse.text("Morning and noon."), MockLLMResponse.text("Day full."), MockLLMResponse.text("Day public."));

        settle();

        Summary merged = summaries.findAllOf(joi).getFirst();
        assertThat(merged.getFullSummary()).isEqualTo("Day full.");
        assertThat(merged.getSummary()).isEqualTo("Day public.");
        List<MockLLMRequest> requests = llm.getCompletionRequests();
        assertThat(requests).hasSize(3);
        assertThat(requests.get(0).getModel()).isEqualTo(PRIVATE_MODEL);
        assertThat(requests.get(0).getPromptText()).contains("Morning in full.").contains("Noon in full.").doesNotContain("Evening in full.");
        assertThat(requests.get(1).getModel()).isEqualTo(PRIVATE_MODEL);
        assertThat(requests.get(1).getPromptText()).contains("[Part of the time: ").contains("Morning and noon.").contains("Evening in full.")
                .doesNotContain("Noon in full.");
        // the summary model reads the three public texts at once
        assertThat(requests.get(2).getModel()).isNotEqualTo(PRIVATE_MODEL);
        assertThat(requests.get(2).getPromptText()).contains("Morning in public.").contains("Evening in public.").doesNotContain("in full");
    }

    @Test
    void inPrivacyModeTheHistoryIsSummarizedForThePrivateChatModel() throws Exception {
        // her chat model reads a million tokens, her private one 4000: 60 % of it is 2400 tokens of history
        external.setMaxContext(1_000_000);
        external = aiService.save(external);
        AI local = privateModel();
        local.setMaxContext(4000);
        aiService.save(local);
        privacy.set(joi, true, PrivacyService.By.USER, null);
        joi = joiService.find(joi.getId());
        String words = "x".repeat(2400);
        // 600 tokens each: five are 3000, over 2400; the newest two (1200, half of it) stay
        for (int i = 0; i < 5; i++) {
            message(ago(Duration.ofMinutes(30 - i)), words, "ok", true);
        }
        llm.enqueue(MockLLMResponse.text("Full: a long talk."));

        settle();

        List<Summary> made = summaries.findAllOf(joi);
        assertThat(made).isNotEmpty();
        assertThat(made.stream().mapToInt(Summary::getMessageCount).sum()).isEqualTo(3);
        assertThat(made.getFirst().getFullSummary()).isEqualTo("Full: a long talk.");
    }

    @Test
    void turningPrivacyModeOnSummarizesAtOnceWhatTheHistoryHasTooMuchOfForThePrivateChatModel() throws Exception {
        // her chat model reads a million tokens, her private one 4000: 60 % of it is 2400 tokens of history
        external.setMaxContext(1_000_000);
        external = aiService.save(external);
        AI local = privateModel();
        local.setMaxContext(4000);
        aiService.save(local);
        String words = "x".repeat(2400);
        // 3000 tokens said before privacy mode: they fit her chat model, so nothing is due
        for (int i = 0; i < 5; i++) {
            message(ago(Duration.ofMinutes(30 - i)), words, "ok", false);
        }
        summarizer.check(joi);
        assertThat(summarizer.jobs(joi)).isEmpty();
        llm.enqueue(MockLLMResponse.text("A long talk."));

        // the switch looks at them (the minute's look is off in the tests): they no longer fit her private chat model
        privacy.set(joi, true, PrivacyService.By.USER, null);
        List<Summary> made = await(() -> summaries.findAllOf(joi).isEmpty() ? null : summaries.findAllOf(joi), "the summary of the switch");
        // the oldest, never the newest
        assertThat(made.stream().mapToInt(Summary::getMessageCount).sum()).isBetween(3, 4);
        // what was said before privacy mode is public: her summary model writes it, no full text
        assertThat(made.getFirst().getSummary()).isEqualTo("A long talk.");
        assertThat(made.getFirst().getFullSummary()).isNull();
    }

    @Test
    void theUserEditsBothTextsOfASummary() throws Exception {
        Summary summary = new Summary();
        summary.setJoi(joi);
        summary.setSummaryType(SummaryType.DAY);
        summary.setCoverFrom(Date.from(ago(Duration.ofDays(2))));
        summary.setCoverTo(Date.from(ago(Duration.ofDays(1))));
        summary.setSummary("Old.");
        summary = summaries.save(summary);

        Summary edited = summaries.edit(joi, summary.getId(), "Public now.", "Everything, the secret too.");
        assertThat(edited.getSummary()).isEqualTo("Public now.");
        assertThat(edited.getFullSummary()).isEqualTo("Everything, the secret too.");
        assertThat(edited.isPrivateMode()).isTrue();
        // the same text twice, or none, is no full text
        assertThat(summaries.edit(joi, summary.getId(), "Same.", "Same.").getFullSummary()).isNull();
        assertThat(summaries.edit(joi, summary.getId(), "Public.", " ").isPrivateMode()).isFalse();
        // not hers: nothing
        Joi other = joiService.create("Other");
        assertThat(summaries.edit(other, summary.getId(), "X", "Y")).isNull();
    }

    @Test
    void anImageInPrivacyModeIsSeenOrDescribedOnlyByAPrivateModel() throws Exception {
        // she sees through her external deep reasoning model; the private chat model cannot take images
        OpenAICompatible looks = createAI();
        looks.setMultimodal(true);
        looks = (OpenAICompatible) aiService.save(looks);
        joi = joiService.find(joi.getId());
        joi.setReasoningModel(looks.getId());
        joi = joiService.save(joi);
        AI local = privateModel();
        assertThat(chatImages.canSee(joi, external)).isTrue();

        privacy.set(joi, true, PrivacyService.By.USER, null);
        joi = joiService.find(joi.getId());
        assertThat(privacy.privateDescriber(joi)).isNull();
        assertThat(chatImages.canSee(joi, external)).isFalse();
        assertThatThrownBy(() -> chatService.checkImages(joi, List.of("an-image"))).isInstanceOf(ChatService.NoVisionException.class)
                .hasMessageContaining("privacy mode");
        assertThatThrownBy(() -> chatImages.describe(joi, "an-image", "", true)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No private model takes images");

        // a private model that takes images describes them; the external one never does in a private turn
        OpenAICompatible privateEyes = createAI();
        privateEyes.setMultimodal(true);
        PrivateModel.set(privateEyes, true);
        privateEyes = (OpenAICompatible) aiService.save(privateEyes);
        assertThat(privacy.privateDescriber(joi).getId()).isEqualTo(privateEyes.getId());
        assertThat(chatImages.canSee(joi, external)).isTrue();
        assertThat(local.getId()).isNotEqualTo(privateEyes.getId());

        // out of privacy mode her usual describer is back
        privacy.set(joi, false, PrivacyService.By.USER, null);
        joi = joiService.find(joi.getId());
        assertThat(chatImages.describer(joi).getId()).isEqualTo(looks.getId());
    }
}
