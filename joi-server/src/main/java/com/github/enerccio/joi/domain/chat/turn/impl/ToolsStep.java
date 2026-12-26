package com.github.enerccio.joi.domain.chat.turn.impl;

import com.github.enerccio.joi.domain.chat.turn.TurnController;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.chat.turn.TurnStepBase;
import com.github.enerccio.joi.domain.chat.turn.TurnStepType;
import com.github.enerccio.joi.domain.chat.turn.TurnToolProvider;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;

/**
 * The functions she may call: none of its own, the {@link TurnToolProvider}s and then the listeners of
 * {@link TurnEvents#COLLECT_TOOLS} add theirs.
 */
public class ToolsStep extends TurnStepBase {

    @Override
    protected void onStep(TurnController controller) throws Exception {
        controller.setFunctions(FunctionSet.empty());
        controller.emitEvent(TurnEvents.COLLECT_TOOLS, controller::next);
    }

    @Override
    public TurnStepType getType() {
        return TurnStepType.TOOLS;
    }
}
