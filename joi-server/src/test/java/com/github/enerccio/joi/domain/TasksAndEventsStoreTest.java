package com.github.enerccio.joi.domain;

import com.github.enerccio.joi.domain.collections.*;
import com.github.enerccio.joi.domain.model.impl.*;
import com.github.enerccio.joi.domain.service.*;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/** The queries of the tasks with their transcripts and of the queued events. */
class TasksAndEventsStoreTest extends PlatformTestBase {

    private static final long HOUR = 3_600_000L;

    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private JoiTaskService joiTaskService;
    @Autowired
    private JoiTaskMessageService joiTaskMessageService;
    @Autowired
    private QueuedEventService queuedEventService;

    private Joi joi;

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.save(new Joi());
    }

    private ChatMessage message(long at, String input) throws Exception {
        ChatMessage message = new ChatMessage();
        message.setJoi(joi);
        message.setType(ChatMessageType.USER);
        message.setSentAt(new Date(at));
        message.setInput(input);
        return chatMessageService.save(message);
    }

    @Test
    void queuedTasksAndTheirTranscript() throws Exception {
        JoiTask queued = new JoiTask();
        queued.setJoi(joi);
        queued.setOriginMessage(message(HOUR, "compare the GPUs"));
        queued = joiTaskService.save(queued);
        JoiTask done = new JoiTask();
        done.setJoi(joi);
        done.setStatus(JoiTaskStatus.DONE);
        joiTaskService.save(done);

        JoiTaskMessage first = new JoiTaskMessage();
        first.setRole(TaskMessageRole.USER);
        first.setContent("instructions");
        joiTaskMessageService.append(queued, first);
        JoiTaskMessage second = new JoiTaskMessage();
        second.setContent("answer");
        joiTaskMessageService.append(queued, second);

        assertThat(joiTaskService.findQueued(joi)).extracting(JoiTask::getId).containsExactly(queued.getId());
        assertThat(joiTaskMessageService.findByTask(queued)).extracting(JoiTaskMessage::getContent, JoiTaskMessage::getOrdinal)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("instructions", 0), org.assertj.core.groups.Tuple.tuple("answer", 1));
    }

    @Test
    void queuedEventsWaitUntilDelivered() throws Exception {
        QueuedEvent later = event("setting.changed", 2 * HOUR);
        QueuedEvent earlier = event("model.added", HOUR);

        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getKind)
                .containsExactly("model.added", "setting.changed");

        ChatMessage delivered = message(3 * HOUR, null);
        queuedEventService.markDelivered(earlier, delivered);

        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getId).containsExactly(later.getId());
        assertThat(queuedEventService.find(earlier.getId()).getDeliveredIn().getId()).isEqualTo(delivered.getId());
    }

    private QueuedEvent event(String kind, long at) throws Exception {
        QueuedEvent event = new QueuedEvent();
        event.setJoi(joi);
        event.setKind(kind);
        event.setOccurredAt(new Date(at));
        return queuedEventService.save(event);
    }
}
