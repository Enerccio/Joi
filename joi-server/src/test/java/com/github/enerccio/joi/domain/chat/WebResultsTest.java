package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.model.impl.WebResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The blocks of web results and the notes they become in her later prompts ({@link WebResults}). */
class WebResultsTest {

    private static WebResult result(long id, WebResultKind kind, String label, String content) {
        WebResult result = new WebResult();
        result.setId(id);
        result.setKind(kind);
        result.setLabel(label);
        result.setContent(content);
        return result;
    }

    @Test
    void aLongBlockIsANoteAndAShortOneStays() {
        String page = WebResults.block(result(7, WebResultKind.PAGE, "https://a.example/x", "Page text " + "word ".repeat(400)));
        String answer = WebResults.block(result(8, WebResultKind.TASK, "cats", "Cats sleep a lot (https://b.example)."));
        String text = "[Your research ended.]\n" + answer + "\nAnd you read:\n" + page + "\nThe end.";

        assertThat(WebResults.isBlock(page)).isTrue();
        assertThat(WebResults.isBlock(text)).isFalse();
        String brief = WebResults.brief(text);
        assertThat(brief).contains("[Your research ended.]").contains("Cats sleep a lot").contains("The end.")
                .contains("[Web result r7: the page https://a.example/x. You read it then; it is not shown again here. recall_web_result with \"r7\"")
                .doesNotContain("word word");
        // the same every time, and a note is left as it is
        assertThat(WebResults.brief(text)).isEqualTo(brief);
        assertThat(WebResults.brief(brief)).isEqualTo(brief);
        assertThat(WebResults.brief("no results")).isEqualTo("no results");
        assertThat(WebResults.brief(null)).isNull();
    }

    @Test
    void theKeysIgnoreCaseSpacesAndTheFragment() {
        assertThat(WebResults.searchKey(null, "Capital  of France")).isEqualTo(WebResults.searchKey(null, "capital of france"))
                .isNotEqualTo(WebResults.searchKey("brave", "capital of france"));
        assertThat(WebResults.pageKey("https://a.example/x#top")).isEqualTo(WebResults.pageKey(" https://a.example/x "))
                .isNotEqualTo(WebResults.pageKey("https://a.example/y"));
        assertThat(WebResults.what(WebResultKind.SEARCH, "cats")).isEqualTo("a search for \"cats\"");
    }
}
