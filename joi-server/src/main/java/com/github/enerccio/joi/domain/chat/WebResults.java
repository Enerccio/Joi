package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.model.impl.WebResult;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How a result from the web is written for her: a block that names it by its reference ({@code r12}), so she can read it again with
 * {@value WebResultTools#RECALL}, and the note it becomes in her later prompts. A block is shown in full once, in the turn it came in
 * (as the result of her call, or in the event of a task); every later prompt shows the note instead when the text is long
 * ({@link #BRIEF_CHARS}), the same note in every prompt, so the model server's cache of the prompt holds. A short one (a research
 * task's answer, usually) stays as it is.
 */
public final class WebResults {

    /** A block longer than this is a note in her later prompts. */
    public static final int BRIEF_CHARS = 1500;

    private static final Pattern BLOCK = Pattern.compile("\\[Web result (r\\d+): ([^\\]\\n]*)]\\n(.*?)\\n\\[End of web result \\1]",
            Pattern.DOTALL);

    private WebResults() {
    }

    /** Her reference to it. */
    public static String reference(WebResult result) {
        return "r" + result.getId();
    }

    /** What it is, in a few words: a search for "...", the page ..., the research "...". */
    public static String what(WebResultKind kind, String label) {
        String named = StringUtils.abbreviate(StringUtils.normalizeSpace(StringUtils.defaultString(label)), 200);
        return switch (kind) {
            case SEARCH -> "a search for \"" + named + "\"";
            case PAGE -> "the page " + named;
            case TASK -> "the research \"" + named + "\"";
        };
    }

    /** The block she is given: its reference and what it is, the text, its end. */
    public static String block(WebResult result) {
        return "[Web result " + reference(result) + ": " + what(result.getKind(), result.getLabel()) + "]\n"
                + StringUtils.strip(StringUtils.defaultString(result.getContent())) + "\n[End of web result " + reference(result) + "]";
    }

    /** Whether the text is already one block (a task that only did one search or page brings its block back). */
    public static boolean isBlock(String text) {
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
                    + WebResultTools.RECALL + " with \"" + matcher.group(1) + "\" brings its text back if you need it.]";
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** The key a search is found by while fresh: the source (null for the first that answers) and the words, case and spaces aside. */
    public static String searchKey(String source, String query) {
        return DigestUtils.sha256Hex(StringUtils.defaultString(source).toLowerCase(Locale.ROOT) + "\n"
                + StringUtils.normalizeSpace(StringUtils.defaultString(query)).toLowerCase(Locale.ROOT));
    }

    /** The key a page is found by while fresh: its address, without the fragment. */
    public static String pageKey(String url) {
        String address = StringUtils.strip(StringUtils.defaultString(url));
        int hash = address.indexOf('#');
        return DigestUtils.sha256Hex(hash < 0 ? address : address.substring(0, hash));
    }
}
