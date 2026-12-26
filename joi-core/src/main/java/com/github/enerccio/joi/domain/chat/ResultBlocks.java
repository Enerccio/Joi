package com.github.enerccio.joi.domain.chat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The blocks a result from the web is written in for her, and how her history shows them. A block names the result by its reference
 * ({@code r12}), so she can read it again with {@value #RECALL}. It is shown in full once, in the turn it came in (as the result of
 * her call, or in the event of a task); every later prompt shows the note of {@link #brief} instead when the text is long
 * ({@link #BRIEF_CHARS}), the same note in every prompt, so the model server's cache of the prompt holds. A short one (a research
 * task's answer, usually) stays as it is.
 * <p>
 * The history holds blocks of earlier turns whatever offers functions now, so its format is the core's. The words of the block and of the note
 * never change: they are in the stored messages and in the prompts the model server keeps.
 */
public final class ResultBlocks {

    /** The function she reads a result again with, as the note names it. */
    public static final String RECALL = "recall_web_result";

    /** A block with a text longer than this is a note in her later prompts. */
    public static final int BRIEF_CHARS = 1500;

    private static final Pattern BLOCK = Pattern.compile("\\[Web result (r\\d+): ([^\\]\\n]*)]\\n(.*?)\\n\\[End of web result \\1]",
            Pattern.DOTALL);

    private ResultBlocks() {
    }

    /**
     * The block of a result: its reference and what it is, the text, its end.
     *
     * @param reference her reference to it, {@code r} and a number
     * @param what      what it is, in a few words on one line
     */
    static String of(String reference, String what, String text) {
        return "[Web result " + reference + ": " + what + "]\n" + text + "\n[End of web result " + reference + "]";
    }

    /** Whether the text is one block and nothing else. */
    static boolean isBlock(String text) {
        return text != null && BLOCK.matcher(text.strip()).matches();
    }

    /**
     * The text as her later prompts show it: every long block is a note of what it was and how to read it again. The same text gives
     * the same note every time.
     */
    public static String brief(String text) {
        if (text == null || !text.contains("[Web result r")) {
            return text;
        }
        Matcher matcher = BLOCK.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String body = matcher.group(3);
            String replacement = body.length() <= BRIEF_CHARS ? matcher.group()
                    : "[Web result " + matcher.group(1) + ": " + matcher.group(2) + ". You read it then; it is not shown again here. "
                    + RECALL + " with \"" + matcher.group(1) + "\" brings its text back if you need it.]";
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
