package com.github.enerccio.joi.ui.tabs;

import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.workspace.JoiWorkspace;
import com.github.enerccio.joi.ui.workspace.parts.AdminPart;
import com.github.enerccio.joi.ui.workspace.parts.UserSettingsPart;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.ui.widgets.HTabSheet;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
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

/** The tabs of an application that adds none to the core's, in their order: her dialog, the workspace, the administration, User Settings. */
class CoreTabOrderTest extends PlatformTestBase {

    @Autowired
    private JoiService joiService;

    private UI ui;

    @BeforeEach
    void setUp() {
        ui = new UI();
        UI.setCurrent(ui);
    }

    @AfterEach
    void tearDown() {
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

    private static HTabSheet sheet(Component workspace) {
        return (HTabSheet) workspace.getChildren().filter(HTabSheet.class::isInstance).findFirst().orElseThrow();
    }

    @Test
    void herDialog() throws Exception {
        login();
        JoiDialog dialog = new JoiDialog(joiService.create("Mira"));
        dialog.create();
        assertThat(tabs(dialog.getTabs())).extracting(Tab::getLabel).containsExactly("About", "Bodies", "Animations", "Templates",
                "Memories", "Summaries", "Chats");
    }

    @Test
    void theWorkspace() throws Exception {
        login();
        JoiWorkspace workspace = new JoiWorkspace();
        HTabSheet sheet = sheet(workspace.create());
        assertThat(tabs(sheet)).extracting(CoreTabOrderTest::caption).containsExactly("Jois", "Bodies", "Clips", "Animations", "Models", "Trash", "User Settings");
        assertThat(workspace.storeState().get("tab").getAsString()).isEqualTo("jois");
    }

    @Test
    void theAdministration() throws Exception {
        loginAdmin();
        assertThat(labels((TabSheet) new AdminPart().create())).containsExactly("Users", "GPUs", "App settings", "API access", "Extensions",
                "Update", "Jobs", "Database Backups", "Cleanup", "Resource Files");
    }

    @Test
    void userSettings() throws Exception {
        login();
        Component settings = new UserSettingsPart().create();
        TabSheet sheet = (TabSheet) settings.getChildren().filter(TabSheet.class::isInstance).findFirst().orElseThrow();
        assertThat(labels(sheet)).containsExactly("General", "Prompts", "Personalities", "Moods", "Access", "Extensions");
    }
}
