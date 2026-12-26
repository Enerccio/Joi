package com.github.enerccio.joi.ui.workspace.parts;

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
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.TabSheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.PropertyAccessorFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every prompt template of an application in both Templates tabs: the attribute it is stored under on the user setting and on an assistant,
 * its label, and their order. The application's test names the templates.
 */
abstract class PromptTemplatesTestBase extends PlatformTestBase {

    /** The stored attributes with the labels, in the order of the tabs. */
    private final Map<String, String> templates;

    /** @param templates every template of the application, the attribute it is stored under with its label, in the order of the tabs */
    PromptTemplatesTestBase(Map<String, String> templates) {
        this.templates = templates;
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

    private List<TextAreaPopoverComponent> templatesTab(Joi joi) throws Exception {
        JoiDialog dialog = new JoiDialog(joiService.find(joi.getId()));
        dialog.create();
        Tab tab = IntStream.range(0, dialog.getTabs().getTabCount()).mapToObj(dialog.getTabs()::getTabAt).filter(t -> t.getLabel().equals("Templates")).findFirst().orElseThrow();
        return areas(dialog.getTabs().getComponent(tab));
    }

    private static String own(String attribute) {
        return "My own " + attribute;
    }

    private void write(Object target) {
        templates.keySet().forEach(attribute -> PropertyAccessorFactory.forBeanPropertyAccess(target).setPropertyValue(attribute, own(attribute)));
    }

    private static Object read(Object source, String attribute) {
        return PropertyAccessorFactory.forBeanPropertyAccess(source).getPropertyValue(attribute);
    }

    /** The built-in text of a template. */
    String builtIn(JoiDefaults defaults, String attribute) throws Exception {
        return (String) JoiDefaults.class.getMethod(attribute).invoke(defaults);
    }

    @Test
    void whatTheUserStoredIsInTheAreaOfItsTemplateAndIsStoredThereAgain() throws Exception {
        JoiUserSetting setting = personaService.getUserSetting();
        write(setting);
        settingService.save(setting);

        UserSettingsPart part = new UserSettingsPart();
        List<TextAreaPopoverComponent> areas = prompts(part);
        assertThat(areas).extracting(TextAreaPopoverComponent::getLabel).containsExactlyElementsOf(templates.values());
        assertThat(areas).extracting(TextAreaPopoverComponent::getValue).containsExactlyElementsOf(templates.keySet().stream().map(PromptTemplatesTestBase::own).toList());

        for (TextAreaPopoverComponent area : areas) {
            area.setValue(area.getValue() + ", changed");
        }
        part.clickSave();
        JoiUserSetting stored = personaService.getUserSetting();
        for (String attribute : templates.keySet()) {
            assertThat(read(stored, attribute)).isEqualTo(own(attribute) + ", changed");
        }
    }

    @Test
    void whatIsStoredOnAnAssistantIsInHerTemplatesTabAndIsStoredThereAgain() throws Exception {
        Joi joi = joiService.update(joiService.create("Mira"), this::write);

        List<TextAreaPopoverComponent> areas = templatesTab(joi);
        assertThat(areas).extracting(TextAreaPopoverComponent::getLabel).containsExactlyElementsOf(templates.values());
        assertThat(areas).extracting(TextAreaPopoverComponent::getValue).containsExactlyElementsOf(templates.keySet().stream().map(PromptTemplatesTestBase::own).toList());

        areas.forEach(area -> area.setValue(area.getValue() + ", changed"));
        Joi stored = joiService.find(joi.getId());
        for (String attribute : templates.keySet()) {
            assertThat(read(stored, attribute)).isEqualTo(own(attribute) + ", changed");
        }
    }

    @Test
    void anEmptyAreaShowsTheBuiltInText() throws Exception {
        JoiDefaults defaults = personaService.defaults();
        List<TextAreaPopoverComponent> areas = prompts(new UserSettingsPart());
        List<TextAreaPopoverComponent> hers = templatesTab(joiService.create("Mira"));
        int i = 0;
        for (String attribute : templates.keySet()) {
            assertThat(areas.get(i).getPlaceholder()).isEqualTo(builtIn(defaults, attribute));
            assertThat(hers.get(i++).getPlaceholder()).isEqualTo(builtIn(defaults, attribute));
        }
    }
}
