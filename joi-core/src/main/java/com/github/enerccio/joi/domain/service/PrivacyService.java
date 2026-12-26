package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.llm.commons.domain.model.impl.AI;

import java.util.function.Consumer;

/**
 * Privacy mode (see {@code DESIGN.md} → Privacy mode): a switch per assistant. While it is on, what is said is private (the message's
 * {@code privateMode}), her turns run on a private model ({@code PrivateModel}), and what she writes down is a private memory. A summary of
 * private messages has a full text, written by a private model, and a public one, written without them, with notes that privacy mode was
 * entered and left in their place. An external model only ever gets the public text.
 */
public interface PrivacyService {

    /** Who switched it, for the note in the conversation. */
    enum By {
        /** The user, in the web UI. */
        USER,
        /** The user, on a node (its name is given). */
        NODE,
        /** She did, asked to ({@code set_privacy_mode}). */
        HER
    }

    /**
     * Turns privacy mode on or off for the assistant of the user in scope: the switch is stored, a note is put in the conversation and
     * her nodes are told. Nothing happens when it is already so.
     *
     * @param node the name of the node with {@link By#NODE}, else ignored
     * @return whether it changed
     * @throws IllegalStateException when it is to be turned on and the user has no private chat model
     */
    boolean set(Joi joi, boolean on, By by, String node) throws Exception;

    /** The model her turn runs on: her chat model, or with privacy mode on a private one ({@link #privateChatModel}); null for none. */
    AI turnModel(Joi joi) throws Exception;

    /** The model of her turns in privacy mode: {@link #privateRole} of {@code CHAT}; null for none. */
    AI privateChatModel(Joi joi) throws Exception;

    /**
     * The model privacy mode uses for a role, always one marked private (null for none):
     * <ol>
     *     <li>the one chosen for the role in privacy mode (hers, else the user's: {@code privateChatModel}, {@code privateReasoningModel},
     *     {@code privateAuxiliaryModel}, {@code privateSummaryModel}), while it is still marked private;</li>
     *     <li>the model of the role itself (hers, else the user's) when it is private;</li>
     *     <li>the first private model of the user marked for the role;</li>
     *     <li>the same for the role it falls back to: a summary to the auxiliary model, that to the deep reasoning model, that to the
     *     chat model, as the roles do outside privacy mode.</li>
     * </ol>
     */
    AI privateRole(Joi joi, com.github.enerccio.joi.domain.collections.TextLLMType role) throws Exception;

    /**
     * The private model that writes the full text of a summary: {@link #privateRole} of {@code SUMMARY}, with {@code preferred} (the
     * summary model the summarizer chose) before the fallbacks when it is private; null for none.
     */
    AI privateModel(Joi joi, AI preferred) throws Exception;

    /**
     * The private model that describes an image in a private turn whose model cannot see: the private deep reasoning model, then the
     * private chat model ({@link #privateRole}), when it takes images, else the first private model of the user that takes images;
     * null for none.
     */
    AI privateDescriber(Joi joi) throws Exception;

    /** What her system prompt says while privacy mode is on ({@code PRIVACY_PROMPT}), null while it is off. */
    String prompt(Joi joi) throws Exception;

    /** Calls the watcher with the new state whenever privacy mode of the assistant changes. Remove it when its owner goes away. */
    Registration watch(Joi joi, Consumer<Boolean> onChange);
}
