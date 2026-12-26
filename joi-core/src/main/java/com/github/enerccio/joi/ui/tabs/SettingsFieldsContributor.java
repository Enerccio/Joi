package com.github.enerccio.joi.ui.tabs;

import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.Component;

import java.util.List;

/**
 * Adds fields of the application to two pages of the core's settings, which are stored with the page's own: Administration → App settings
 * (after the core's fields) and User Settings → General (after the day). Every bean of this type is asked each time a page is built, in
 * the order of Spring's {@code @Order} ({@link TabContributors}).
 */
public interface SettingsFieldsContributor {

    /** Fields of the App settings, which store what they show themselves. */
    interface AppFields {

        /** Builds what is shown, once. */
        List<Component> create() throws Exception;

        /** Shows what is stored now. */
        void refresh() throws Exception;

        /** Stores what is shown, after the page stored its own. */
        void save() throws Exception;
    }

    /** Fields of a user setting. */
    interface UserFields {

        /** Builds the fields, once; a change of one is unsaved until the page is saved. */
        List<AbstractField<?, ?>> create();

        /** Shows what the setting has. */
        void load(JoiUserSetting setting);

        /** Puts what is shown into the setting; the page stores it. */
        void store(JoiUserSetting setting);
    }

    /** New fields for an App settings page. */
    AppFields appFields();

    /** New fields for the General tab of User Settings. */
    UserFields userFields();
}
