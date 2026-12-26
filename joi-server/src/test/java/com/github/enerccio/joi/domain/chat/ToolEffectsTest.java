package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What the providers of the application say of their functions, asked without a turn. */
class ToolEffectsTest extends PlatformTestBase {

    @Autowired
    private ToolEffects effects;

    @Test
    void gesturesAndLooksChangeNothing() {
        assertThat(effects.changesState(AnimationTools.PLAY_ANIMATION)).isFalse();
        assertThat(effects.changesState(ExpressionTools.SET_EXPRESSION)).isFalse();
        assertThat(effects.needsNoAnswer(ExpressionTools.SET_EXPRESSION)).isTrue();
        assertThat(effects.changesState(BodyTools.LIST_OUTFITS)).isFalse();
        assertThat(effects.changesState(BodyTools.LIST_BODIES)).isFalse();
        assertThat(effects.changesState(MemoryTools.RECALL)).isFalse();
        assertThat(effects.changesState(WebResultTools.RECALL)).isFalse();
        assertThat(WorkspaceTools.READ_ONLY).noneMatch(effects::changesState);
        assertThat(DirectWebTools.READ_ONLY).noneMatch(effects::changesState);
    }

    @Test
    void everythingElseChangesState() {
        assertThat(effects.changesState(BodyTools.CHANGE_BODY_PART)).isTrue();
        assertThat(effects.changesState(BodyTools.SET_OUTFIT)).isTrue();
        assertThat(effects.changesState(BodyTools.SWITCH_BODY)).isTrue();
        assertThat(effects.changesState(MemoryTools.REMEMBER)).isTrue();
        // her stance is kept, but its result gives the model nothing to answer
        assertThat(effects.changesState(AnimationTools.SET_STANCE)).isTrue();
        assertThat(effects.changesState(AnimationTools.END_STANCE)).isTrue();
        assertThat(effects.needsNoAnswer(AnimationTools.SET_STANCE)).isTrue();
        assertThat(effects.needsNoAnswer(AnimationTools.END_STANCE)).isTrue();
        // a node's tool, and one nobody listed
        assertThat(effects.changesState("peters-macbook-air__notify")).isTrue();
        assertThat(effects.changesState("something_new")).isTrue();
    }

    @Test
    void whatNeedsNoAnswer() {
        assertThat(List.of(AnimationTools.PLAY_ANIMATION, MoodTools.SET_MOOD, "peters-macbook-air__notify")).allMatch(effects::needsNoAnswer);
        assertThat(List.of(MemoryTools.RECALL, BodyTools.SET_OUTFIT, "peters-macbook-air__read_file", "something_new")).noneMatch(effects::needsNoAnswer);
        // a call without a name
        assertThat(effects.needsNoAnswer(null)).isFalse();
        assertThat(effects.changesState(null)).isFalse();
    }
}
