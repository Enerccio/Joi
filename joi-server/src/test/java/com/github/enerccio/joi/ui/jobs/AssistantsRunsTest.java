package com.github.enerccio.joi.ui.jobs;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.collections.JoiTaskStatus;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiTaskService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** What the assistants do now, the second list of the page {@code /jobs}. */
class AssistantsRunsTest extends PlatformTestBase {

    @Autowired
    private ChatService chatService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private JoiTaskService taskService;

    private Registration hold;
    private Joi joi;

    @BeforeEach
    void setUp() throws Exception {
        UI.setCurrent(new UI());
        login();
        joi = joiService.create("Mira");
        joi.setChatModel(createAI().getId());
        joi = joiService.save(joi);
    }

    @AfterEach
    void tearDown() {
        if (hold != null) {
            hold.unregister();
        }
        UI.setCurrent(null);
    }

    /**
     * What the assistants of this test's user do. The list itself is the administrator's view of every user's assistants, and the turns and
     * tasks that other test classes left running or waiting are in it (the order the classes run in decides), so the test looks at its own.
     */
    private List<AssistantsRunsGrid.Activity> activities() throws Exception {
        String mine = joi.getOwner().getLogin();
        return new AssistantsRunsGrid().activities().stream().filter(row -> row.user().equals(mine)).toList();
    }

    @Test
    void nothingIsShownWhileNoAssistantDoesAnything() throws Exception {
        assertThat(activities()).isEmpty();
    }

    @Test
    void aTurnThatRunsAndOneThatWaitsForItAreShownWithTheAssistant() throws Exception {
        CountDownLatch inference = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        hold = chatService.addEventListener(TurnEvents.BEFORE_INFERENCE, (event, chain) -> {
            if (first.getAndSet(false)) {
                inference.countDown();
                CompletableFuture.runAsync(() -> {
                    try {
                        release.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    chain.next();
                });
            } else {
                chain.next();
            }
        });
        llm.enqueue(MockLLMResponse.text("One."), MockLLMResponse.text("Two."));

        CompletableFuture<ChatService.Result> running = chatService.chat(joi, new TurnInput("First", null, false, false), null);
        assertThat(inference.await(30, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<ChatService.Result> waiting = chatService.chat(joi, new TurnInput("Second", null, false, false), null);

        List<AssistantsRunsGrid.Activity> shown = activities();
        assertThat(shown).hasSize(2).allSatisfy(row -> {
            assertThat(row.assistant()).isEqualTo("Mira");
            assertThat(row.user()).isNotBlank();
            assertThat(row.what()).isEqualTo("Chat turn");
        });
        assertThat(shown.stream().map(AssistantsRunsGrid.Activity::state)).anyMatch(state -> state.startsWith("Running"))
                .anyMatch(state -> state.equals("Waits for the turn before it"));

        release.countDown();
        running.get(30, TimeUnit.SECONDS);
        waiting.get(30, TimeUnit.SECONDS);
        assertThat(activities()).isEmpty();
    }

    private JoiTask task(JoiTaskStatus status) throws Exception {
        JoiTask task = new JoiTask();
        task.setJoi(joi);
        task.setRole(TextLLMType.DEEP_REASONING);
        task.setTool("web_search");
        task.setTitle("a question");
        task.setStatus(status);
        return taskService.save(task);
    }

    @Test
    void herOpenTasksAreShownWithTheirState() throws Exception {
        List<JoiTask> open = List.of(task(JoiTaskStatus.WAITING), task(JoiTaskStatus.QUEUED));
        task(JoiTaskStatus.DONE);
        try {
            assertThat(activities()).extracting(AssistantsRunsGrid.Activity::assistant, AssistantsRunsGrid.Activity::what, AssistantsRunsGrid.Activity::state)
                    .containsExactly(tuple("Mira", "Task: web_search", "Waits for your answer"), tuple("Mira", "Task: web_search", "Waiting in the queue"));

            // an application without tasks shows her turns and summaries alone
            AssistantsRunsGrid grid = new AssistantsRunsGrid();
            ReflectionTestUtils.setField(grid, "contributors", new DefaultListableBeanFactory().getBeanProvider(RunsContributor.class));
            assertThat(grid.activities()).noneMatch(row -> row.user().equals(joi.getOwner().getLogin()));
        } finally {
            for (JoiTask task : open) {
                task.setStatus(JoiTaskStatus.CANCELLED);
                taskService.save(task);
            }
        }
    }
}
