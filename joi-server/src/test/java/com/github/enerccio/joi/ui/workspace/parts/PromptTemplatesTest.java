package com.github.enerccio.joi.ui.workspace.parts;

import com.github.enerccio.joi.defaults.AssistantDefaults;
import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.test.ComponentTree;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.ui.widgets.TextAreaPopoverComponent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.tabs.TabSheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.PropertyAccessorFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every prompt template of the application, the core's and the assistant's, in both Templates tabs: the attribute it is stored under on
 * the user setting and on an assistant, its label, and their order.
 */
class PromptTemplatesTest extends PlatformTestBase {

    /** The stored attributes with the labels, in the order of the tabs. A name here never changes: users have texts under it. */
    private static final Map<String, String> TEMPLATES = new LinkedHashMap<>();

    static {
        TEMPLATES.put("masterTemplate", "Master system template");
        TEMPLATES.put("summaryPrompt", "Conversation summary prompt");
        TEMPLATES.put("daySummaryPrompt", "Day summary prompt");
        TEMPLATES.put("weekSummaryPrompt", "Week summary prompt");
        TEMPLATES.put("monthSummaryPrompt", "Month summary prompt");
        TEMPLATES.put("yearSummaryPrompt", "Year summary prompt");
        TEMPLATES.put("summaryEvent", "Summary made (event)");
        TEMPLATES.put("privacyPrompt", "Privacy mode (in her system prompt while it is on)");
        TEMPLATES.put("privacyEntered", "Privacy mode turned on (in place of the private messages, for an external model)");
        TEMPLATES.put("privacyLeft", "Privacy mode turned off (after the private messages, for an external model)");
        TEMPLATES.put("factsPrompt", "Memories prompt (facts to remember)");
        TEMPLATES.put("bodyPrompt", "Body section (the body she is in, put into {{#body}})");
        TEMPLATES.put("bodyState", "Her body now (what she wears, how she looks, her stance: added to the newest message only, so a change does not make the model read her history again)");
        TEMPLATES.put("selfImagePrompt", "Appearance prompt (a model described from its snapshots)");
        TEMPLATES.put("partImagePrompt", "Part prompt (a toggle described from close-ups, shown and hidden)");
        TEMPLATES.put("outfitImagePrompt", "Outfit prompt (an outfit described from the renders of the model in it)");
        TEMPLATES.put("firstBootEvent", "First waking up (the event when she first wakes up on a node)");
        TEMPLATES.put("connectedEvent", "User is back (the event when the user comes back to her on a node)");
        TEMPLATES.put("lookingGlassEnteredEvent", "On the Looking Glass (the event when the user moves her onto a Looking Glass)");
        TEMPLATES.put("lookingGlassExitedEvent", "Off the Looking Glass (the event when the user moves her back into the window)");
        TEMPLATES.put("serverRestartedEvent", "Server was down (the event when the server was down and a node connected to it again)");
        TEMPLATES.put("messageStamp", "Time of a message (the line before a message of the user or an event: when it was said)");
        TEMPLATES.put("recalledMemories", "Memories that fit a message (added to the message of the user)");
        TEMPLATES.put("imageNote", "An image of the user, for a chat model that cannot see (added to the message of the user)");
        TEMPLATES.put("toolImages", "The pictures of her tools' results (a file, a screenshot; in a message after the results)");
        TEMPLATES.put("imageDescriptionPrompt", "Describing an image of the user (the request to a model that can see, for a chat model that cannot)");
        TEMPLATES.put("partRequestEvent", "Asked to change a part (the event when her personality lets her decide on it)");
        TEMPLATES.put("webPrompt", "The web (what she is told in her system prompt about looking things up, when she can search)");
        TEMPLATES.put("webTaskPrompt", "Web task (what the stronger model is told when it searches the web or reads a page for her)");
        TEMPLATES.put("extensionTaskPrompt", "Extension task (what the stronger model is told when it does a task of an extension for her, such as reading a book)");
        TEMPLATES.put("taskEvent", "Task ended (the event when a search or a page she asked for is done, failed, or was not allowed)");
        TEMPLATES.put("extensionEvent", "Extension reports (the event when an extension tells her something, such as an alert she set)");
        TEMPLATES.put("alertEvent", "Alerts (the event when an alert she set goes off: her note and what her function answered)");
        TEMPLATES.put("deliveryLostNote", "A reply cut off (the note before the next message when a device lost its connection while her reply was delivered)");
    }

    @Autowired
    private PersonaService personaService;
    @Autowired
    private SettingService settingService;
    @Autowired
    private JoiService joiService;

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

    private static List<TextAreaPopoverComponent> areas(Component tab) {
        return ComponentTree.all(tab, TextAreaPopoverComponent.class).toList();
    }

    /** A new User Settings part with its Prompts tab. */
    private static List<TextAreaPopoverComponent> prompts(UserSettingsPart part) throws Exception {
        Component content = part.create();
        part.refresh();
        TabSheet tabs = ComponentTree.all(content, TabSheet.class).findFirst().orElseThrow();
        return areas(tabs.getComponent(tabs.getTabAt(1)));
    }

    private List<TextAreaPopoverComponent> templates(Joi joi) throws Exception {
        JoiDialog dialog = new JoiDialog(joiService.find(joi.getId()));
        dialog.create();
        return areas(dialog.getTabs().getComponent(dialog.getTabs().getTabAt(4)));
    }

    private static String own(String attribute) {
        return "My own " + attribute;
    }

    private static void write(Object target) {
        TEMPLATES.keySet().forEach(attribute -> PropertyAccessorFactory.forBeanPropertyAccess(target).setPropertyValue(attribute, own(attribute)));
    }

    private static Object read(Object source, String attribute) {
        return PropertyAccessorFactory.forBeanPropertyAccess(source).getPropertyValue(attribute);
    }

    /** The built-in text: the assistant's own, else the core's. */
    private static String builtIn(JoiDefaults defaults, String attribute) throws Exception {
        for (Method method : AssistantDefaults.class.getMethods()) {
            if (method.getName().equals(attribute)) {
                return (String) method.invoke(AssistantDefaults.forLanguage(defaults.getLanguage()));
            }
        }
        return (String) JoiDefaults.class.getMethod(attribute).invoke(defaults);
    }

    @Test
    void whatTheUserStoredIsInTheAreaOfItsTemplateAndIsStoredThereAgain() throws Exception {
        JoiUserSetting setting = personaService.getUserSetting();
        write(setting);
        settingService.save(setting);

        UserSettingsPart part = new UserSettingsPart();
        List<TextAreaPopoverComponent> areas = prompts(part);
        assertThat(areas).extracting(TextAreaPopoverComponent::getLabel).containsExactlyElementsOf(TEMPLATES.values());
        assertThat(areas).extracting(TextAreaPopoverComponent::getValue).containsExactlyElementsOf(TEMPLATES.keySet().stream().map(PromptTemplatesTest::own).toList());

        for (TextAreaPopoverComponent area : areas) {
            area.setValue(area.getValue() + ", changed");
        }
        part.clickSave();
        JoiUserSetting stored = personaService.getUserSetting();
        for (String attribute : TEMPLATES.keySet()) {
            assertThat(read(stored, attribute)).isEqualTo(own(attribute) + ", changed");
        }
    }

    @Test
    void whatIsStoredOnAnAssistantIsInHerTemplatesTabAndIsStoredThereAgain() throws Exception {
        Joi joi = joiService.update(joiService.create("Mira"), PromptTemplatesTest::write);

        List<TextAreaPopoverComponent> areas = templates(joi);
        assertThat(areas).extracting(TextAreaPopoverComponent::getLabel).containsExactlyElementsOf(TEMPLATES.values());
        assertThat(areas).extracting(TextAreaPopoverComponent::getValue).containsExactlyElementsOf(TEMPLATES.keySet().stream().map(PromptTemplatesTest::own).toList());

        areas.forEach(area -> area.setValue(area.getValue() + ", changed"));
        Joi stored = joiService.find(joi.getId());
        for (String attribute : TEMPLATES.keySet()) {
            assertThat(read(stored, attribute)).isEqualTo(own(attribute) + ", changed");
        }
    }

    @Test
    void anEmptyAreaShowsTheBuiltInText() throws Exception {
        JoiDefaults defaults = personaService.defaults();
        List<TextAreaPopoverComponent> areas = prompts(new UserSettingsPart());
        List<TextAreaPopoverComponent> hers = templates(joiService.create("Mira"));
        int i = 0;
        for (String attribute : TEMPLATES.keySet()) {
            assertThat(areas.get(i).getPlaceholder()).isEqualTo(builtIn(defaults, attribute));
            assertThat(hers.get(i++).getPlaceholder()).isEqualTo(builtIn(defaults, attribute));
        }
    }
}
