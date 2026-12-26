package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/** What the assistant's providers say of their functions, beside the core's ({@code ToolEffectsTest} of joi-core). */
class AssistantToolEffectsTest extends PlatformTestBase {

    @Autowired
    private ToolEffects effects;

    @Test
    void looksChangeNothing() {
        assertThat(effects.changesState(WebResultTools.RECALL)).isFalse();
        assertThat(WorkspaceTools.READ_ONLY).noneMatch(effects::changesState);
        assertThat(DirectWebTools.READ_ONLY).noneMatch(effects::changesState);
        // the core's are asked too
        assertThat(effects.changesState(AnimationTools.PLAY_ANIMATION)).isFalse();
    }

    @Test
    void theToolsOfANodeChangeStateAndOnlyItsGesturesNeedNoAnswer() {
        assertThat(effects.changesState("peters-macbook-air__notify")).isTrue();
        assertThat(effects.changesState("something_new")).isTrue();
        assertThat(effects.needsNoAnswer("peters-macbook-air__notify")).isTrue();
        assertThat(effects.needsNoAnswer("peters-macbook-air__read_file")).isFalse();
    }
}
