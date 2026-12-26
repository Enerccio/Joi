package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.model.impl.WebResult;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.Locale;

/**
 * How a result from the web ({@link WebResult}) is written for her: as its block ({@link ResultBlocks}), named by its reference
 * ({@code r12}), what it was and its text; and the keys a fresh one is found by.
 */
public final class WebResults {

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
        return ResultBlocks.of(reference(result), what(result.getKind(), result.getLabel()),
                StringUtils.strip(StringUtils.defaultString(result.getContent())));
    }

    /** Whether the text is already one block (a task that only did one search or page brings its block back). */
    public static boolean isBlock(String text) {
        return ResultBlocks.isBlock(text);
    }

    /** The text as her later prompts show it, see {@link ResultBlocks#brief}. */
    public static String brief(String text) {
        return ResultBlocks.brief(text);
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
