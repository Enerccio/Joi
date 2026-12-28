package com.github.enerccio.joi.ui.settings;

import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.settings.AssistantAppSettings;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.ui.tabs.SettingsFieldsContributor;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.textfield.IntegerField;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/** Administration → App settings: how long a file she offers can be downloaded ({@link AssistantAppSettings}). */
@Configurable
public class FileOfferFields implements SettingsFieldsContributor.AppFields {

    @Autowired
    private Localization loc;

    @Autowired
    private JoiAppSettingsService appSettingsService;

    private IntegerField fileOfferHours;

    @Override
    public List<Component> create() {
        fileOfferHours = new IntegerField(loc.getValue(A_L.LABEL_FILE_OFFER_HOURS));
        fileOfferHours.setMin(0);
        fileOfferHours.setStepButtonsVisible(true);
        fileOfferHours.setWidth("20em");
        fileOfferHours.setHelperText(loc.getValue(A_L.HELP_FILE_OFFER_HOURS));
        return List.of(fileOfferHours);
    }

    @Override
    public void refresh() throws Exception {
        fileOfferHours.setValue(appSettingsService.part(AssistantAppSettings.class, AssistantAppSettings.DEFAULT).fileOfferHoursOrDefault());
    }

    @Override
    public void save() throws Exception {
        appSettingsService.savePart(new AssistantAppSettings(fileOfferHours.getValue() == null ? 0 : fileOfferHours.getValue()));
    }
}
