package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.chat.ResultBlocks;
import com.github.enerccio.joi.domain.chat.ToolUsage;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer.EstimatedImageTokenizer;
import org.apache.commons.lang3.StringUtils;

import java.util.Collection;
import java.util.List;

/**
 * About how many tokens a message of her history takes in a prompt, without a tokenizer: what the summaries' budget and the
 * prompt's bound of her history count.
 */
public final class MessageTokens {

    /** Characters per token of the estimate of the words. */
    public static final int CHARS_PER_TOKEN = 4;

    private MessageTokens() {
    }

    /**
     * The exchange: its words, and the user's images (the notes written about them when a model that cannot see got those instead,
     * else their estimate by pixels kept on the message; an image of a message stored before the estimate counts as one of unknown
     * size), and the calls of her tools that stay in her history with what they answered ({@code ToolUsage.kept}). Her tools' pictures
     * are not counted: they are given to the model only in their turn.
     */
    public static int of(ChatMessage message) {
        // as her prompts show it: a long web result is a note there (ResultBlocks.brief)
        long chars = StringUtils.length(ResultBlocks.brief(message.getInput())) + StringUtils.length(message.getResponse());
        for (ToolUsage usage : ToolUsage.fromJson(message.getToolCalls())) {
            if (usage.kept()) {
                chars += StringUtils.length(usage.name()) + StringUtils.length(usage.arguments()) + StringUtils.length(ResultBlocks.brief(usage.result()));
            }
        }
        long images = 0;
        List<String> notes = message.imageNoteTexts();
        if (!notes.isEmpty()) {
            for (String note : notes) {
                chars += StringUtils.length(note);
            }
        } else if (message.getImageTokens() != null) {
            images = message.getImageTokens();
        } else {
            images = message.imageUuids().size() * EstimatedImageTokenizer.UNKNOWN_TOKENS;
        }
        return (int) Math.min(Integer.MAX_VALUE, (chars + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN + images);
    }

    /** A text, such as a prompt. */
    public static int of(String text) {
        return (int) Math.min(Integer.MAX_VALUE, ((long) StringUtils.length(text) + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN);
    }

    /** The messages together. */
    public static long of(Collection<ChatMessage> messages) {
        long sum = 0;
        for (ChatMessage message : messages) {
            sum += of(message);
        }
        return sum;
    }
}
