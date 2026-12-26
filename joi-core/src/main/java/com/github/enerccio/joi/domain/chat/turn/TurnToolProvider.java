package com.github.enerccio.joi.domain.chat.turn;

import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;

/**
 * A source of functions for her turns: a bean of this type is asked at {@link TurnEvents#COLLECT_TOOLS} of every turn, and when her
 * functions are collected for an alert ({@code ChatService.alertFunctions}). It is found by its type ({@link TurnToolProviders}), so the
 * chat turn does not know who offers what. The providers are asked by their {@link #order()}, then the listeners of the event.
 * <p>
 * The model reads the functions before the history, so what a provider offers and where it stands is the start of a prompt the model
 * server keeps in its cache: offer the same functions, with the same descriptions and schemas, in every turn, and never move a provider.
 */
public interface TurnToolProvider {

    /**
     * The place of its functions among those of the others, the lowest first; no two providers have the same one (the server does not
     * start). The numbers are 100 apart, so that a new provider fits between two: the core's own are in {@link CoreToolOrder}, and an
     * application on the core keeps its own in a class of its own.
     */
    int order();

    /**
     * Adds its functions with {@code event.setFunctions(event.getFunctions().and(mine))}. One that fails is left out of the turn, which
     * goes on.
     */
    void collect(TurnControllerEvent event) throws Exception;

    /**
     * Whether the function is one of its own that changes nothing (a look, a gesture), see {@code ToolEffects.changesState}. Asked of
     * any name, also outside a turn.
     */
    default boolean readOnly(String function) {
        return false;
    }

    /** Whether the function is one of its own whose result says nothing the model could use, see {@code ToolEffects.needsNoAnswer}. */
    default boolean noAnswer(String function) {
        return false;
    }

    /**
     * After the calls of a round were answered: a message for the model that follows their results (the pictures she asked to see), null
     * for none. One that fails fails the turn.
     */
    default LLMChatMessage afterRound(TurnController controller) throws Exception {
        return null;
    }
}
