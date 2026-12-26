package com.github.enerccio.joi.domain.tools;

import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.persona.PersonaAttributes;
import com.github.enerccio.joi.domain.persona.PromptField;
import com.github.enerccio.joi.domain.templates.AlertEventTemplateData;
import com.github.enerccio.joi.domain.templates.ExtensionEventTemplateData;
import com.github.enerccio.joi.domain.templates.ExtensionTaskTemplateData;
import com.github.enerccio.joi.domain.templates.NodeEventTemplateData;
import com.github.enerccio.joi.domain.templates.TaskEventTemplateData;
import com.github.enerccio.joi.domain.templates.WebPromptTemplateData;
import com.github.enerccio.joi.domain.templates.WebTaskTemplateData;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.llm.commons.domain.templates.TemplateData;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The assistant's prompt templates, with their numbers among the core's ({@code JoiPromptField}): what she is told when a node connects or
 * shows her on a Looking Glass, about the web, by her tasks, her alerts and the extensions, and what the stronger model is told in a task.
 */
public enum AssistantPromptField implements PromptField {
    FIRST_BOOT_EVENT(1700, "firstBootEvent", NodeEventTemplateData.class, J_L.LABEL_FIRST_BOOT_EVENT,
            PersonaAttributes::getFirstBootEvent, PersonaAttributes::setFirstBootEvent, JoiDefaults::firstBootEvent),
    CONNECTED_EVENT(1800, "connectedEvent", NodeEventTemplateData.class, J_L.LABEL_CONNECTED_EVENT,
            PersonaAttributes::getConnectedEvent, PersonaAttributes::setConnectedEvent, JoiDefaults::connectedEvent),
    LOOKING_GLASS_ENTERED_EVENT(1900, "lookingGlassEnteredEvent", NodeEventTemplateData.class, J_L.LABEL_LOOKING_GLASS_ENTERED_EVENT,
            PersonaAttributes::getLookingGlassEnteredEvent, PersonaAttributes::setLookingGlassEnteredEvent, JoiDefaults::lookingGlassEnteredEvent),
    LOOKING_GLASS_EXITED_EVENT(2000, "lookingGlassExitedEvent", NodeEventTemplateData.class, J_L.LABEL_LOOKING_GLASS_EXITED_EVENT,
            PersonaAttributes::getLookingGlassExitedEvent, PersonaAttributes::setLookingGlassExitedEvent, JoiDefaults::lookingGlassExitedEvent),
    SERVER_RESTARTED_EVENT(2100, "serverRestartedEvent", NodeEventTemplateData.class, J_L.LABEL_SERVER_RESTARTED_EVENT,
            PersonaAttributes::getServerRestartedEvent, PersonaAttributes::setServerRestartedEvent, JoiDefaults::serverRestartedEvent),
    WEB_PROMPT(2800, "webPrompt", WebPromptTemplateData.class, J_L.LABEL_WEB_PROMPT,
            PersonaAttributes::getWebPrompt, PersonaAttributes::setWebPrompt, JoiDefaults::webPrompt),
    WEB_TASK_PROMPT(2900, "webTaskPrompt", WebTaskTemplateData.class, J_L.LABEL_WEB_TASK_PROMPT,
            PersonaAttributes::getWebTaskPrompt, PersonaAttributes::setWebTaskPrompt, JoiDefaults::webTaskPrompt),
    EXTENSION_TASK_PROMPT(3000, "extensionTaskPrompt", ExtensionTaskTemplateData.class, J_L.LABEL_EXTENSION_TASK_PROMPT,
            PersonaAttributes::getExtensionTaskPrompt, PersonaAttributes::setExtensionTaskPrompt, JoiDefaults::extensionTaskPrompt),
    TASK_EVENT(3100, "taskEvent", TaskEventTemplateData.class, J_L.LABEL_TASK_EVENT,
            PersonaAttributes::getTaskEvent, PersonaAttributes::setTaskEvent, JoiDefaults::taskEvent),
    EXTENSION_EVENT(3200, "extensionEvent", ExtensionEventTemplateData.class, J_L.LABEL_EXTENSION_EVENT,
            PersonaAttributes::getExtensionEvent, PersonaAttributes::setExtensionEvent, JoiDefaults::extensionEvent),
    ALERT_EVENT(3300, "alertEvent", AlertEventTemplateData.class, J_L.LABEL_ALERT_EVENT,
            PersonaAttributes::getAlertEvent, PersonaAttributes::setAlertEvent, JoiDefaults::alertEvent);

    private final Definition definition;

    AssistantPromptField(int order, String templateName, Class<? extends TemplateData> dataClass, J_L label,
                         Function<PersonaAttributes, String> get, BiConsumer<PersonaAttributes, String> set, Function<JoiDefaults, String> fallback) {
        definition = new Definition(order, templateName, dataClass, label, get, set, fallback);
    }

    @Override
    public Definition definition() {
        return definition;
    }
}
