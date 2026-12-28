package com.github.enerccio.joi.domain.tools;

import com.github.enerccio.joi.defaults.AssistantDefaults;
import com.github.enerccio.joi.domain.persona.PersonaAttributes;
import com.github.enerccio.joi.domain.persona.PromptField;
import com.github.enerccio.joi.domain.templates.AlertEventTemplateData;
import com.github.enerccio.joi.domain.templates.ExtensionEventTemplateData;
import com.github.enerccio.joi.domain.templates.ExtensionTaskTemplateData;
import com.github.enerccio.joi.domain.templates.NodeEventTemplateData;
import com.github.enerccio.joi.domain.templates.TaskEventTemplateData;
import com.github.enerccio.joi.domain.templates.WebPromptTemplateData;
import com.github.enerccio.joi.domain.templates.WebTaskTemplateData;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.llm.commons.domain.templates.TemplateData;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The assistant's prompt templates, with their numbers among the core's ({@code JoiPromptField}): what she is told when a node connects or
 * shows her on a Looking Glass, about the web, by her tasks, her alerts and the extensions, and what the stronger model is told in a task.
 */
public enum AssistantPromptField implements PromptField {
    FIRST_BOOT_EVENT(1700, "firstBootEvent", NodeEventTemplateData.class, A_L.LABEL_FIRST_BOOT_EVENT,
            PersonaAttributes::getFirstBootEvent, PersonaAttributes::setFirstBootEvent, AssistantDefaults::firstBootEvent),
    CONNECTED_EVENT(1800, "connectedEvent", NodeEventTemplateData.class, A_L.LABEL_CONNECTED_EVENT,
            PersonaAttributes::getConnectedEvent, PersonaAttributes::setConnectedEvent, AssistantDefaults::connectedEvent),
    LOOKING_GLASS_ENTERED_EVENT(1900, "lookingGlassEnteredEvent", NodeEventTemplateData.class, A_L.LABEL_LOOKING_GLASS_ENTERED_EVENT,
            PersonaAttributes::getLookingGlassEnteredEvent, PersonaAttributes::setLookingGlassEnteredEvent, AssistantDefaults::lookingGlassEnteredEvent),
    LOOKING_GLASS_EXITED_EVENT(2000, "lookingGlassExitedEvent", NodeEventTemplateData.class, A_L.LABEL_LOOKING_GLASS_EXITED_EVENT,
            PersonaAttributes::getLookingGlassExitedEvent, PersonaAttributes::setLookingGlassExitedEvent, AssistantDefaults::lookingGlassExitedEvent),
    SERVER_RESTARTED_EVENT(2100, "serverRestartedEvent", NodeEventTemplateData.class, A_L.LABEL_SERVER_RESTARTED_EVENT,
            PersonaAttributes::getServerRestartedEvent, PersonaAttributes::setServerRestartedEvent, AssistantDefaults::serverRestartedEvent),
    WEB_PROMPT(2800, "webPrompt", WebPromptTemplateData.class, A_L.LABEL_WEB_PROMPT,
            PersonaAttributes::getWebPrompt, PersonaAttributes::setWebPrompt, AssistantDefaults::webPrompt),
    WEB_TASK_PROMPT(2900, "webTaskPrompt", WebTaskTemplateData.class, A_L.LABEL_WEB_TASK_PROMPT,
            PersonaAttributes::getWebTaskPrompt, PersonaAttributes::setWebTaskPrompt, AssistantDefaults::webTaskPrompt),
    EXTENSION_TASK_PROMPT(3000, "extensionTaskPrompt", ExtensionTaskTemplateData.class, A_L.LABEL_EXTENSION_TASK_PROMPT,
            PersonaAttributes::getExtensionTaskPrompt, PersonaAttributes::setExtensionTaskPrompt, AssistantDefaults::extensionTaskPrompt),
    TASK_EVENT(3100, "taskEvent", TaskEventTemplateData.class, A_L.LABEL_TASK_EVENT,
            PersonaAttributes::getTaskEvent, PersonaAttributes::setTaskEvent, AssistantDefaults::taskEvent),
    EXTENSION_EVENT(3200, "extensionEvent", ExtensionEventTemplateData.class, A_L.LABEL_EXTENSION_EVENT,
            PersonaAttributes::getExtensionEvent, PersonaAttributes::setExtensionEvent, AssistantDefaults::extensionEvent),
    ALERT_EVENT(3300, "alertEvent", AlertEventTemplateData.class, A_L.LABEL_ALERT_EVENT,
            PersonaAttributes::getAlertEvent, PersonaAttributes::setAlertEvent, AssistantDefaults::alertEvent);

    private final Definition definition;

    AssistantPromptField(int order, String templateName, Class<? extends TemplateData> dataClass, A_L label,
                         Function<PersonaAttributes, String> get, BiConsumer<PersonaAttributes, String> set, Function<AssistantDefaults, String> fallback) {
        definition = new Definition(order, templateName, dataClass, label, get, set,
                defaults -> fallback.apply(AssistantDefaults.forLanguage(defaults.getLanguage())));
    }

    @Override
    public Definition definition() {
        return definition;
    }
}
