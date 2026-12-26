package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.settings.JoiAppSettings;
import com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.springframework.beans.factory.annotation.Autowired;

/** {@link JoiAppSettingsService} on the application's settings. */
public class JoiAppSettingsServiceImpl implements JoiAppSettingsService {

    @Autowired
    private SettingService settingService;

    @Autowired
    private AdminGuard adminGuard;

    private final Gson gson = new Gson();

    @Override
    @CommonTxReadOnly
    public JoiAppSettings get() throws Exception {
        return part(JoiAppSettings.class, JoiAppSettings.DEFAULT);
    }

    @Override
    @CommonTx
    public void save(JoiAppSettings joiSettings) throws Exception {
        savePart(joiSettings == null ? JoiAppSettings.DEFAULT : joiSettings);
    }

    @Override
    @CommonTxReadOnly
    public <T extends Record> T part(Class<T> type, T fallback) throws Exception {
        JsonObject attributes = settingService.getOrCreateApp(AppSettings.class).getAttributes();
        if (attributes != null && attributes.has(JoiAppSettings.KEY)) {
            try {
                T stored = gson.fromJson(attributes.get(JoiAppSettings.KEY), type);
                if (stored != null) {
                    return stored;
                }
            } catch (RuntimeException e) {
                // a broken text is the defaults
            }
        }
        return fallback;
    }

    @Override
    @CommonTx
    public void savePart(Record part) throws Exception {
        adminGuard.requireAdmin();
        AppSettings settings = settingService.getOrCreateApp(AppSettings.class);
        JsonObject attributes = settings.getAttributes();
        if (attributes == null) {
            attributes = new JsonObject();
            settings.setAttributes(attributes);
        }
        JsonObject stored = attributes.get(JoiAppSettings.KEY) instanceof JsonObject object ? object : new JsonObject();
        gson.toJsonTree(part).getAsJsonObject().asMap().forEach(stored::add);
        attributes.add(JoiAppSettings.KEY, stored);
        settingService.save(settings);
    }

    @Override
    @CommonTxReadOnly
    public boolean localServersAllowed() throws Exception {
        return adminGuard.isAdmin() || get().usersMayUseLocalServers();
    }
}
