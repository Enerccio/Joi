package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.summary.SummaryDays;
import com.github.enerccio.joi.domain.summary.SummaryText;
import com.github.enerccio.joi.domain.templates.PrivacyTemplateData;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.apache.commons.lang3.StringUtils;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * The public view of the messages, for a prompt that goes to an external model (her history, the public pass of a summary): each run of
 * private messages is left out, and notes that privacy mode was entered ({@code PRIVACY_ENTERED}) and left ({@code PRIVACY_LEFT}) stand
 * in its place. The same messages give the same notes every time, so the model server's cache of the prompt holds.
 */
public final class PrivacyNotes {

    private PrivacyNotes() {
    }

    /** A piece of the public view: a public message, or a run of private ones left out. */
    public sealed interface Piece {
    }

    /** A public message, as it is. */
    public record Said(ChatMessage message) implements Piece {
    }

    /**
     * Private messages left out: the first was sent at {@code from}, the last at {@code to}; {@code left} when privacy mode was left after
     * them (a public message follows, or the mode is off now).
     */
    public record Hidden(Instant from, Instant to, boolean left) implements Piece {
    }

    /** Whether any of the messages is private. */
    public static boolean anyPrivate(List<ChatMessage> messages) {
        return messages.stream().anyMatch(ChatMessage::isPrivateMode);
    }

    /**
     * The messages with each run of private ones as one {@link Hidden}.
     *
     * @param stillOn whether privacy mode is on now: a run at the end was not left then
     */
    public static List<Piece> publicView(List<ChatMessage> messages, boolean stillOn) {
        List<Piece> pieces = new ArrayList<>();
        Instant from = null;
        Instant to = null;
        for (ChatMessage message : messages) {
            if (message.isPrivateMode()) {
                Instant sent = message.getSentAt().toInstant();
                from = from == null ? sent : from;
                to = sent;
                continue;
            }
            if (from != null) {
                pieces.add(new Hidden(from, to, true));
                from = null;
            }
            pieces.add(new Said(message));
        }
        if (from != null) {
            pieces.add(new Hidden(from, to, !stillOn));
        }
        return pieces;
    }

    /** The notes of a run left out: that privacy mode was entered, and that it was left when it was. */
    public static String notes(PersonaService persona, Joi joi, Hidden hidden) throws Exception {
        String entered = note(persona, joi, JoiPromptField.PRIVACY_ENTERED, hidden.from());
        if (!hidden.left()) {
            return entered;
        }
        String left = note(persona, joi, JoiPromptField.PRIVACY_LEFT, hidden.to());
        return StringUtils.isBlank(entered) ? left : StringUtils.isBlank(left) ? entered : entered + "\n" + left;
    }

    private static String note(PersonaService persona, Joi joi, JoiPromptField field, Instant time) throws Exception {
        PrivacyTemplateData data = new PrivacyTemplateData();
        data.setTime(moment(time));
        return StringUtils.strip(persona.render(joi, field, data));
    }

    /** A moment as the notes say it: a day and a time in the server's zone. */
    public static String moment(Instant time) {
        return new SummaryText(new SummaryDays(LocalTime.MIDNIGHT, AppClock.INSTANCE.getZone())).moment(time);
    }
}
