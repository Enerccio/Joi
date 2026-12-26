package com.github.enerccio.joi.ui.main;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.service.JoiTaskService;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.jobs.RunsContributor;
import com.github.enerccio.llm.commons.loc.Localization;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

/** Her tasks on {@code /jobs}: running, queued, or waiting for the user's answer. */
public class TaskRuns implements RunsContributor {

    @Autowired
    private Localization loc;

    @Autowired
    private JoiTaskService taskService;

    @Override
    public List<Run> runs(Joi joi) throws Exception {
        List<Run> runs = new ArrayList<>();
        for (JoiTask task : taskService.findOpen(joi)) {
            String state = switch (task.getStatus()) {
                case RUNNING -> loc.getValue(J_L.ACTIVITY_RUNNING);
                case WAITING -> loc.getValue(A_L.ACTIVITY_WAITS_FOR_YOU);
                default -> loc.getValue(J_L.ACTIVITY_QUEUED);
            };
            runs.add(new Run(String.format(loc.getValue(A_L.ACTIVITY_TASK), task.getTool()), state, task.getStartedAt()));
        }
        return runs;
    }
}
