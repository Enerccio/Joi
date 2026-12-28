package com.github.enerccio.joi.ui.workspace.parts;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.dialogs.joi.JoiAboutPart;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;


import static org.assertj.core.api.Assertions.assertThat;

/** The Joi dialog of the application, the core's tabs and the assistant's together (what is in the core's: {@code JoisPartTest} of joi-core). */
class AssistantDialogTest extends PlatformTestBase {

    @Autowired
    private JoiService joiService;
    @Autowired
    private PersonaService personaService;
    @Autowired
    private SettingService settingService;
    @Autowired
    private Localization loc;

    private UI ui;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        ui = null;
    }

    private JoiDialog dialog(Joi joi) throws Exception {
        JoiDialog dialog = new JoiDialog(joiService.find(joi.getId()));
        dialog.create();
        return dialog;
    }

    @Test
    void theDialogHasItsTabsAndShowsTheInheritedValues() throws Exception {
        JoiUserSetting setting = personaService.getUserSetting();
        setting.setUserName("Pat");
        setting.setSummaryPrompt("The user's summary: {{conversation}}");
        settingService.save(setting);

        JoiDialog dialog = dialog(joiService.create("Kairo"));

        assertThat(dialog.getHeaderTitle()).isEqualTo("Kairo");
        // About, Bodies, Profiles, Animations, Templates, Memories, Summaries, Chats, Tasks, Files
        assertThat(dialog.getTabs().getTabCount()).isEqualTo(11);
        assertThat(dialog.getTabs().getTabAt(10).getLabel()).isEqualTo(loc.getValue(J_L.LABEL_FILES));
        assertThat(dialog.getTabs().getTabAt(9).getLabel()).isEqualTo(loc.getValue(A_L.LABEL_EVENTS_TAB));
        assertThat(dialog.getTabs().getTabAt(0).getLabel()).isEqualTo(loc.getValue(J_L.LABEL_ABOUT));
        assertThat(dialog.getTabs().getTabAt(1).getLabel()).isEqualTo(loc.getValue(J_L.LABEL_BODIES));
        assertThat(dialog.getTabs().getTabAt(2).getLabel()).isEqualTo(loc.getValue(A_L.LABEL_PROFILES));
        assertThat(dialog.getTabs().getTabAt(4).getLabel()).isEqualTo(loc.getValue(J_L.LABEL_TEMPLATES));
        assertThat(dialog.getTabs().getTabAt(7).getLabel()).isEqualTo(loc.getValue(J_L.LABEL_CHATS));
        assertThat(dialog.getTabs().getTabAt(8).getLabel()).isEqualTo(loc.getValue(A_L.LABEL_TASKS));
        JoiAboutPart about = dialog.getAboutPart();
        assertThat(about.getNameField().getValue()).isEqualTo("Kairo");
        assertThat(about.getUserNameField().getValue()).isEmpty();
        assertThat(about.getUserNameField().getPlaceholder()).isEqualTo("Pat");
        assertThat(dialog.getTemplatesPart().getArea(JoiPromptField.SUMMARY_PROMPT).getValue()).isEmpty();
        assertThat(dialog.getTemplatesPart().getArea(JoiPromptField.SUMMARY_PROMPT).getPlaceholder())
                .isEqualTo("The user's summary: {{conversation}}");
    }
}
