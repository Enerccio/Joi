package com.github.enerccio.joi.node;

import com.github.enerccio.joi.protocol.node.ApprovalState;
import com.github.enerccio.joi.protocol.node.Manifest;
import com.github.enerccio.joi.protocol.node.ToolDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The user's private marks on the node's tools: a marked tool goes into the manifest with {@code privateOnly} (the server offers it
 * only to a private model), the change is sent as a new manifest, and the marks are kept in {@code node.json}.
 */
class PrivateToolsTest {

    @TempDir
    Path dir;

    private final List<Manifest> manifests = new ArrayList<>();
    private NodeSettings settings;
    private Notifications notifications;
    private NodeTools tools;

    @BeforeEach
    void setUp() throws Exception {
        settings = new NodeSettings(dir);
        notifications = new Notifications(settings, (title, text) -> {
        }, (title, text, seconds) -> true);
        notifications.setMode(Notifications.Mode.ALLOW);
        tools = new NodeTools(notifications).privacyFrom(settings);
        tools.attach(new NodeTools.Frames() {
            @Override
            public void approval(String callId, ApprovalState state, String scope, String via) {
            }

            @Override
            public void manifest(Manifest manifest) {
                manifests.add(manifest);
            }
        });
    }

    private ToolDefinition notify(Manifest manifest) {
        return manifest.tools().stream().filter(tool -> tool.name().equals(Notifications.TOOL)).findFirst().orElseThrow();
    }

    @Test
    void aToolMarkedPrivateIsSentAsPrivateOnlyAndTheMarkIsKept() throws Exception {
        assertThat(tools.names()).contains(Notifications.TOOL);
        assertThat(notify(tools.manifest()).isPrivateOnly()).isFalse();
        assertThat(notify(tools.manifest()).privateOnly()).isNull();

        tools.setPrivate(Notifications.TOOL, true);
        assertThat(manifests).hasSize(1);
        assertThat(notify(manifests.getFirst()).isPrivateOnly()).isTrue();
        // the rest of the tool is as it was
        assertThat(notify(manifests.getFirst()).description()).isEqualTo(notify(tools.manifest()).description());
        // the same again sends nothing
        tools.setPrivate(Notifications.TOOL, true);
        assertThat(manifests).hasSize(1);

        // kept: a node started again reads it
        NodeTools again = new NodeTools(new Notifications(new NodeSettings(dir), (title, text) -> {
        }, (title, text, seconds) -> true)).privacyFrom(new NodeSettings(dir));
        assertThat(again.isPrivate(Notifications.TOOL)).isTrue();

        tools.setPrivate(Notifications.TOOL, false);
        assertThat(notify(manifests.getLast()).isPrivateOnly()).isFalse();
        assertThat(new NodeSettings(dir).node().privateTools).isNull();
    }

    @Test
    void aToolTheNodeDoesNotHaveIsRefused() {
        assertThatThrownBy(() -> tools.setPrivate("nothing", true)).isInstanceOf(IllegalArgumentException.class);
        assertThat(manifests).isEmpty();
    }
}
