package com.github.enerccio.joi;

import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.joi.domain.tools.AssistantPromptField;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.loc.AssistantLocalizationBundleEN;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.loc.JoiLocalizationBundleEN;
import com.github.enerccio.llm.commons.domain.traits.LocalizedAnnotations;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * joi-server's wiring starts on its own migrations (Hibernate validates every entity against them), with Joi's
 * schema, user settings and texts.
 */
class JoiContextTest extends PlatformTestBase {

    @Autowired
    private Configuration configuration;

    @Autowired
    private SettingService settingService;

    @Autowired
    private Localization loc;

    @Test
    void usesJoisSchema() {
        assertThat(configuration.getDatabaseSchema()).isEqualTo(JoiDatabase.SCHEMA);
    }

    @Test
    void userSettingsAreJois() throws Exception {
        login();
        assertThat(settingService.getUserSettingClass()).isEqualTo(JoiUserSetting.class);
        assertThat(settingService.getUserSetting()).isInstanceOf(JoiUserSetting.class);
    }

    @Test
    void textsOfBothLayers() {
        assertThat(loc.getValue(J_L.LABEL_APP_DESC)).isEqualTo("Your personal assistant");
        assertThat(loc.getValue(L.LABEL_LOGIN)).isNotBlank();
    }

    @Test
    void thePlatformTextsSayJoi() {
        assertThat(loc.getValue(L.LABEL_USED_OUTSIDE_THIS_APPLICATION)).isEqualTo("Also used outside Joi");
        assertThat(loc.getValue(L.HELP_GPU_USED_OUTSIDE)).contains("Joi").doesNotContain("Marginalia");
        // the Update tab: Joi has extensions, not plugins
        assertThat(loc.getValue(L.HELP_UPDATE)).contains("Joi", "extensions").doesNotContain("Marginalia", "plugins");
        assertThat(loc.getValue(L.MSG_UPDATE_UP_TO_DATE)).isEqualTo("Joi is up to date.");
    }

    @Test
    void everyKeyOfTheCoreAndOfTheAssistantHasAText() {
        assertThat(J_L.values()).allSatisfy(key -> assertThat(new JoiLocalizationBundleEN().getValue(key)).isNotBlank());
        assertThat(A_L.values()).allSatisfy(key -> assertThat(new AssistantLocalizationBundleEN().getValue(key)).isNotBlank());
        assertThat(loc.getValue(A_L.LABEL_TASKS)).isEqualTo("Tasks");
    }

    @Test
    void theVariablesOfTheAssistantsTemplatesAreDescribed() {
        for (AssistantPromptField field : AssistantPromptField.values()) {
            for (Field variable : field.dataClass().getDeclaredFields()) {
                if (!variable.isSynthetic()) {
                    LocalizationKey key = LocalizedAnnotations.templateDescription(variable);
                    assertThat(key).as(field + "." + variable.getName()).isNotNull();
                    assertThat(loc.getValue(key)).isNotBlank();
                }
            }
        }
    }
}
