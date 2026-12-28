package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.joi.domain.collections.JoiTaskStatus;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.model.impl.Summary;
import com.github.enerccio.joi.domain.summary.ConversationHold;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** A task of hers that is not done yet holds the summary of a pause back (the summaries: {@code SummarizerTest} of joi-core). */
class TaskHoldsSummaryTest extends PlatformTestBase {

    @Autowired
    private SummarizerService summarizer;
    @Autowired
    private SummaryService summaries;
    @Autowired
    private ChatMessageService chatMessages;
    @Autowired
    private JoiService joiService;
    @Autowired
    private JoiTaskService tasks;

    private Joi joi;

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.create("Mira");
        joi.setChatModel(createAI().getId());
        joi = joiService.save(joi);
    }

    private static Instant ago(Duration duration) {
        return AppClock.now().toInstant().minus(duration);
    }

    private ChatMessage message(Instant at, String input, String response) throws Exception {
        ChatMessage message = new ChatMessage();
        message.setJoi(joi);
        message.setType(ChatMessageType.USER);
        message.setSentAt(Date.from(at));
        message.setInput(input);
        message.setResponse(response);
        return chatMessages.save(message);
    }

    private List<Summary> all() throws Exception {
        return summaries.findAllOf(joi);
    }

    private void answers(String... texts) {
        for (String text : texts) {
            llm.enqueue(MockLLMResponse.text(text));
        }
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

    private void awaitNoJobs() throws Exception {
        await(() -> summarizer.jobs(joi).isEmpty() ? Boolean.TRUE : null, "the summary jobs to end");
    }

    private String state() throws Exception {
        return all().stream().map(s -> s.getId() + ":" + s.isPartial() + ":" + s.getCoverFrom().getTime() + ":" + s.getCoverTo().getTime())
                .collect(Collectors.joining(",")) + "/" + llm.getCompletionRequests().size();
    }

    /** Looks at her again and again until nothing more is due. */
    private void settle() throws Exception {
        for (int round = 0; round < 10; round++) {
            String before = state();
            summarizer.check(joi);
            awaitNoJobs();
            if (before.equals(state())) {
                return;
            }
        }
        throw new AssertionError("The summaries never settled");
    }

    @Test
    void aTaskThatIsOpenHoldsTheSummaryBack() throws Exception {
        message(ago(Duration.ofMinutes(180)), "Look it up", "On it.");
        JoiTask task = new JoiTask();
        task.setJoi(joi);
        task.setRole(TextLLMType.DEEP_REASONING);
        task.setTool("web_search");
        task.setTitle("a question");
        task.setStatus(JoiTaskStatus.WAITING);
        task = tasks.save(task);

        summarizer.check(joi);
        awaitNoJobs();
        assertThat(all()).isEmpty();

        task.setStatus(JoiTaskStatus.DONE);
        tasks.save(task);
        answers("She was asked to look something up.");
        settle();
        assertThat(all()).isNotEmpty();
    }

    @Test
    void withNothingThatHoldsConversationsOnlyThePauseDecides() throws Exception {
        message(ago(Duration.ofMinutes(180)), "Look it up", "On it.");
        JoiTask task = new JoiTask();
        task.setJoi(joi);
        task.setRole(TextLLMType.DEEP_REASONING);
        task.setTool("web_search");
        task.setTitle("a question");
        task.setStatus(JoiTaskStatus.WAITING);
        tasks.save(task);
        answers("She was asked to look something up.");

        Object holds = ReflectionTestUtils.getField(summarizer, "holds");
        ReflectionTestUtils.setField(summarizer, "holds", new DefaultListableBeanFactory().getBeanProvider(ConversationHold.class));
        try {
            settle();
        } finally {
            ReflectionTestUtils.setField(summarizer, "holds", holds);
        }
        assertThat(all()).isNotEmpty();
    }
}
