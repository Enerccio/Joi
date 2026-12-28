package com.github.enerccio.joi.ui.tabs;

import com.github.enerccio.joi.domain.extensions.JoiExtensions;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.extensions.ExtensionPart;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.workspace.JoiWorkspace;
import com.github.enerccio.joi.ui.workspace.parts.AdminPart;
import com.github.enerccio.joi.ui.workspace.parts.UserSettingsPart;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.ui.widgets.HTabSheet;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.TabSheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The tabs of the application, the core's and the assistant's, in their order: her dialog, the workspace, the administration, User Settings. */
class TabOrderTest extends PlatformTestBase {

    private static final String OWNER = "tab-order-ext";

    @Autowired
    private JoiService joiService;
    @Autowired
    private JoiExtensions extensions;

    private UI ui;
    private boolean shown;

    @BeforeEach
    void setUp() {
        ui = new UI();
        UI.setCurrent(ui);
    }

    @AfterEach
    void tearDown() {
        extensions.unregisterAll(OWNER);
        UI.setCurrent(null);
        ui = null;
    }

    private static List<Tab> tabs(HTabSheet sheet) {
        return IntStream.range(0, sheet.getTabCount()).mapToObj(sheet::getTabAt).toList();
    }

    private static List<String> labels(TabSheet sheet) {
        return IntStream.range(0, sheet.getTabCount()).mapToObj(i -> sheet.getTabAt(i).getLabel()).toList();
    }

    /** The words of a tab of the workspace, after its icon (a span too). */
    private static String caption(Tab tab) {
        return tab.getChildren().flatMap(Component::getChildren).filter(Span.class::isInstance).map(c -> ((Span) c).getText())
                .reduce((_, last) -> last).orElseThrow();
    }

    private ExtensionPart part(String key, String caption) {
        return new ExtensionPart() {
            @Override
            public String key() {
                return key;
            }

            @Override
            public String caption() {
                return caption;
            }

            @Override
            public Component create() {
                return new Div(caption);
            }

            @Override
            public void shown() {
                shown = true;
            }
        };
    }

    private static HTabSheet sheet(Component workspace) {
        return (HTabSheet) workspace.getChildren().filter(HTabSheet.class::isInstance).findFirst().orElseThrow();
    }

    @Test
    void herDialog() throws Exception {
        login();
        JoiDialog dialog = new JoiDialog(joiService.create("Mira"));
        dialog.create();
        assertThat(tabs(dialog.getTabs())).extracting(Tab::getLabel).containsExactly("About", "Bodies", "Profiles", "Animations", "Templates",
                "Memories", "Summaries", "Chats", "Tasks", "Events", "Files");
    }

    @Test
    void theWorkspaceWithTheTabsOfAnExtension() throws Exception {
        login();
        extensions.addPart(OWNER, part("one", "First of it"));
        extensions.addPart(OWNER, part("two", "Second of it"));
        JoiWorkspace workspace = new JoiWorkspace();
        HTabSheet sheet = sheet(workspace.create());
        assertThat(tabs(sheet)).extracting(TabOrderTest::caption).containsExactly("Jois", "Bodies", "Clips", "Animations", "Models", "Trash",
                "User Settings", "First of it", "Second of it");
        assertThat(workspace.storeState().get("tab").getAsString()).isEqualTo("jois");
        assertThat(workspace.getPart("ext:" + OWNER + ":two")).isNotNull();

        // the state an earlier session stored opens the tab of the extension again
        JsonObject state = new JsonObject();
        state.addProperty("tab", "ext:" + OWNER + ":two");
        workspace.restoreState(state);
        assertThat(caption(sheet.getSelectedTab())).isEqualTo("Second of it");
        assertThat(shown).isTrue();
        assertThat(workspace.storeState().get("tab").getAsString()).isEqualTo("ext:" + OWNER + ":two");
    }

    @Test
    void theAdministration() throws Exception {
        loginAdmin();
        assertThat(labels((TabSheet) new AdminPart().create())).containsExactly("Users", "GPUs", "App settings", "API access", "Tools", "Extensions",
                "Update", "Jobs", "Database Backups", "Cleanup", "Resource Files");
    }

    @Test
    void userSettings() throws Exception {
        login();
        Component settings = new UserSettingsPart().create();
        TabSheet sheet = (TabSheet) settings.getChildren().filter(TabSheet.class::isInstance).findFirst().orElseThrow();
        assertThat(labels(sheet)).containsExactly("General", "Prompts", "Personalities", "Moods", "Access", "Tools", "Extensions");
    }
}
