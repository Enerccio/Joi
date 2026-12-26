package com.github.enerccio.joi.domain.persona;

import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.llm.commons.domain.templates.TemplateData;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import org.apache.commons.lang3.StringUtils;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * A prompt template, resolved along a chain like Marginalia's {@code PromptField} without the folders: the
 * assistant's own value ({@code Joi}), else the user setting, else the built-in default in the prompt language
 * ({@link JoiDefaults}). A blank text is not set. The core's are {@link JoiPromptField}; an application has an enum of its own
 * ({@link PromptFieldContributor}).
 */
public interface PromptField {

    /**
     * What a template is.
     *
     * @param order        its place in the Templates tabs, the lowest first; no two have the same one (the server does not start)
     * @param templateName its name, for its errors; no two have the same one
     * @param dataClass    the data it is rendered with (its variables, shown in the hints)
     * @param label        its label in the Templates tabs
     * @param get          reads what a link of the chain stores
     * @param set          writes it
     * @param fallback     the built-in text
     */
    record Definition(int order, String templateName, Class<? extends TemplateData> dataClass, LocalizationKey label,
                      Function<PersonaAttributes, String> get, BiConsumer<PersonaAttributes, String> set, Function<JoiDefaults, String> fallback) {
    }

    Definition definition();

    /** Its place in the Templates tabs. */
    default int order() {
        return definition().order();
    }

    /** The label of its area in the Templates tabs. */
    default LocalizationKey label() {
        return definition().label();
    }

    /** The name of the template, for its errors. */
    default String templateName() {
        return definition().templateName();
    }

    /** The data the template is rendered with (its variables, shown in the hints). */
    default Class<? extends TemplateData> dataClass() {
        return definition().dataClass();
    }

    /** What the user setting sets, null or blank when it does not. */
    default String ofUser(JoiUserSetting setting) {
        return of(setting);
    }

    /** Sets what the user setting sets; a blank text clears it (the default is used). */
    default void setOfUser(JoiUserSetting setting, String value) {
        setOf(setting, value);
    }

    /** What the link of the chain (the assistant or the user setting) sets, null or blank when it does not. */
    default String of(PersonaAttributes attributes) {
        return attributes == null ? null : definition().get().apply(attributes);
    }

    /** Sets what the link of the chain sets; a blank text clears it (the next link is used). */
    default void setOf(PersonaAttributes attributes, String value) {
        definition().set().accept(attributes, StringUtils.defaultIfBlank(value, null));
    }

    /** The built-in text. */
    default String fallback(JoiDefaults defaults) {
        return definition().fallback().apply(defaults);
    }

    /**
     * The text to use: the first set link of the chain.
     *
     * @param assistant the assistant ({@code Joi}), null for none
     * @param setting  the user setting, may be null
     * @param defaults the built-in texts of the prompt language
     */
    default String resolve(PersonaAttributes assistant, JoiUserSetting setting, JoiDefaults defaults) {
        return resolve(of(assistant), setting, defaults);
    }

    /**
     * The text to use: the first set link of the chain.
     *
     * @param own      the assistant's own value, null or blank for none
     * @param setting  the user setting, may be null
     * @param defaults the built-in texts of the prompt language
     */
    default String resolve(String own, JoiUserSetting setting, JoiDefaults defaults) {
        if (StringUtils.isNotBlank(own)) {
            return own;
        }
        String ofUser = ofUser(setting);
        return StringUtils.isNotBlank(ofUser) ? ofUser : fallback(defaults);
    }
}
