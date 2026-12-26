package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.chat.turn.TurnToolProvider;
import com.github.enerccio.joi.domain.chat.turn.TurnToolProviders;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Which of her functions change something (her body, her memory, a task, the user's machine) and which only look or play. A
 * turn that has done something that changes state is finished even when its client is gone; one that has only looked is dropped
 * with it. Whoever offers a function says what it is ({@link TurnToolProvider#readOnly}, {@link TurnToolProvider#noAnswer}). A function
 * is taken to change state unless its provider says it does not, so a new one is finished by default.
 */
public class ToolEffects {

    @Autowired
    private TurnToolProviders providers;

    /**
     * Whether a function only does something and its result gives the model nothing to say about (so a round that has already said its
     * words and made only such calls needs no round after them): a gesture, a stance taken or ended, an expression, a mood, and a node's {@code notify}.
     */
    public boolean needsNoAnswer(String function) {
        return function != null && providers.all().stream().anyMatch(provider -> provider.noAnswer(function));
    }

    /** Whether calling the function changes state (anything not known to be read-only does, a node's tools included). */
    public boolean changesState(String function) {
        return function != null && providers.all().stream().noneMatch(provider -> provider.readOnly(function));
    }
}
