package com.github.enerccio.joi.ui.jobs;

import com.github.enerccio.joi.domain.collections.JoiTaskStatus;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiTaskService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Her open tasks in the list of what the assistants do now (her turns: {@code AssistantsRunsTest} of joi-core). */
class TaskRunsTest extends PlatformTestBase {

    @Autowired
    private JoiService joiService;
    @Autowired
    private JoiTaskService taskService;

    private Joi joi;

    /** Held here: Vaadin keeps the current UI by a weak reference only. */
    private UI ui;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
        joi = joiService.create("Mira");
        joi.setChatModel(createAI().getId());
        joi = joiService.save(joi);
    }

    @AfterEach
    void tearDown() {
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
