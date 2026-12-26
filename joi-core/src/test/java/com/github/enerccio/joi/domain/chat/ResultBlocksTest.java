package com.github.enerccio.joi.domain.chat;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The words of the blocks and of their notes, letter by letter: they are in the stored messages and in the prompts the model server
 * caches, so they never change. How a web result is written as one is in {@link WebResultsTest}.
 */
class ResultBlocksTest {

    @Test
    void theWordsOfABlockAndOfItsNoteStayAsTheyAre() {
        String text = "x".repeat(ResultBlocks.BRIEF_CHARS + 1);
        String block = ResultBlocks.of("r12", "the page https://a.example/$1", text);
        assertThat(block).isEqualTo("[Web result r12: the page https://a.example/$1]\n" + text + "\n[End of web result r12]");
        assertThat(ResultBlocks.brief("Before.\n" + block + "\nAfter.")).isEqualTo("""
                Before.
                [Web result r12: the page https://a.example/$1. You read it then; it is not shown again here. recall_web_result with "r12" brings its text back if you need it.]
                After.""");
        // as long as it may be: it stays
        String shorter = ResultBlocks.of("r13", "a search for \"cats\"", "x".repeat(ResultBlocks.BRIEF_CHARS));
        assertThat(ResultBlocks.brief(shorter)).isEqualTo(shorter);
    }
}
