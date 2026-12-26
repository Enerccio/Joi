package com.github.enerccio.joi.ui.settings;

import com.github.enerccio.joi.defaults.AssistantDefaults;
import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.ui.tabs.SettingsFieldsContributor;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.textfield.IntegerField;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/** User Settings → General: the minutes a phone may be away without her noticing ({@code JoiUserSetting.phoneReturnMinutes}). */
@Configurable
public class PhoneReturnField implements SettingsFieldsContributor.UserFields {

    @Autowired
    private Localization loc;

    private IntegerField field;

    @Override
    public List<AbstractField<?, ?>> create() {
        field = new IntegerField(loc.getValue(A_L.LABEL_PHONE_RETURN_MINUTES));
        field.setMin(0);
        field.setPlaceholder(String.valueOf(AssistantDefaults.PHONE_RETURN_MINUTES));
        field.setHelperText(loc.getValue(A_L.HELP_PHONE_RETURN_MINUTES));
        field.setClearButtonVisible(true);
        return List.of(field);
    }

    @Override
    public void load(JoiUserSetting setting) {
        field.setValue(setting.getPhoneReturnMinutes());
    }

    @Override
    public void store(JoiUserSetting setting) {
        setting.setPhoneReturnMinutes(field.getValue() == null ? null : Math.max(0, field.getValue()));
    }
}
