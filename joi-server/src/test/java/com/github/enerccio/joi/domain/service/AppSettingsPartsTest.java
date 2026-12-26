package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.settings.AssistantAppSettings;
import com.github.enerccio.joi.domain.settings.JoiAppSettings;
import com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The administrator's settings are one stored object with the core's part and the assistant's: what an installation stored is read by
 * both, and neither erases the other's when it is saved.
 */
class AppSettingsPartsTest extends PlatformTestBase {

    /** What an installation has stored: every value of both, and one no part names. */
    private static final String STORED = """
            {"usersMayUseLocalServers": true, "workspaceMaxFileBytes": 8192, "workspaceMaxTotalBytes": 65536, "workspaceMaxFiles": 12,
             "workspaceMaxImageBytes": 4096, "workspaceMaxArchiveBytes": 16384, "fileOfferHours": 48, "somethingElse": "kept"}""";
    private static final AssistantAppSettings ASSISTANT = new AssistantAppSettings(8192, 65536, 12, 4096, 16384, 48);

    @Autowired
    private SettingService settingService;

    @Autowired
    private JoiAppSettingsService appSettings;

    @BeforeEach
    void anAdministrator() throws Exception {
        loginAdmin();
    }

    @AfterEach
    void nothingStored() throws Exception {
        loginAdmin();
        store(null);
    }

    private void store(JsonElement value) throws Exception {
        AppSettings settings = settingService.getOrCreateApp(AppSettings.class);
        JsonObject attributes = settings.getAttributes() == null ? new JsonObject() : settings.getAttributes();
        attributes.remove(JoiAppSettings.KEY);
        if (value != null) {
            attributes.add(JoiAppSettings.KEY, value);
        }
        settings.setAttributes(attributes);
        settingService.save(settings);
    }

    private JsonObject stored() throws Exception {
        return settingService.getOrCreateApp(AppSettings.class).getAttributes().getAsJsonObject(JoiAppSettings.KEY);
    }

    private AssistantAppSettings assistant() throws Exception {
        return appSettings.part(AssistantAppSettings.class, AssistantAppSettings.DEFAULT);
    }

    @Test
    void whatIsStoredIsReadByBothAndNeitherErasesTheOther() throws Exception {
        store(JsonParser.parseString(STORED));
        assertThat(appSettings.get()).isEqualTo(new JoiAppSettings(true));
        assertThat(assistant()).isEqualTo(ASSISTANT);

        appSettings.save(new JoiAppSettings(false));
        assertThat(appSettings.get().usersMayUseLocalServers()).isFalse();
        assertThat(assistant()).isEqualTo(ASSISTANT);

        appSettings.save(new JoiAppSettings(true));
        appSettings.savePart(new AssistantAppSettings(8192, 65536, 13, 4096, 16384, 48));
        JsonObject expected = JsonParser.parseString(STORED).getAsJsonObject();
        expected.addProperty("workspaceMaxFiles", 13);
        assertThat(stored()).isEqualTo(expected);
    }

    @Test
    void whatOnePartNeverStoredIsItsDefault() throws Exception {
        assertThat(appSettings.get()).isEqualTo(JoiAppSettings.DEFAULT);
        assertThat(assistant()).isEqualTo(AssistantAppSettings.DEFAULT);
        appSettings.save(new JoiAppSettings(true));
        assertThat(assistant()).isEqualTo(AssistantAppSettings.DEFAULT);
        store(JsonParser.parseString("{\"usersMayUseLocalServers\": \"no\", \"workspaceMaxFiles\": 7}"));
        appSettings.savePart(ASSISTANT);
        assertThat(assistant()).isEqualTo(ASSISTANT);
        // not an object: what is saved takes its place
        store(JsonParser.parseString("\"broken\""));
        assertThat(assistant()).isEqualTo(AssistantAppSettings.DEFAULT);
        appSettings.savePart(ASSISTANT);
        assertThat(assistant()).isEqualTo(ASSISTANT);
    }

    @Test
    void onlyAnAdministratorStoresAPart() throws Exception {
        loginAs(createUser());
        assertThatThrownBy(() -> appSettings.savePart(ASSISTANT)).isInstanceOf(SecurityException.class);
        assertThat(assistant()).isEqualTo(AssistantAppSettings.DEFAULT);
    }
}
