package com.github.enerccio.joi.ui.dialogs.joi;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.persona.PromptField;
import com.github.enerccio.joi.domain.persona.PromptFields;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.dialogs.SystemPromptPreviewDialog;
import com.github.enerccio.joi.ui.widgets.PromptAreas;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.service.TemplateService;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.ui.widgets.TemplateHints;
import com.github.enerccio.llm.commons.ui.widgets.TextAreaPopoverComponent;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.Scroller;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Templates tab of a {@link JoiDialog}: her own prompts ({@link PromptFields}). An empty one uses the user's
 * (else the built-in one), shown greyed out. A change is stored at once when the template is valid; an invalid one is
 * reported and not stored.
 */
@Configurable
public class JoiTemplatesPart implements JoiDialogPart {

    @Autowired
    private Localization loc;

    @Autowired
    private PersonaService personaService;

    @Autowired
    private TemplateService templateService;

    @Autowired
    private PromptFields promptFields;

    private final JoiDialog dialog;
    private final Map<PromptField, TextAreaPopoverComponent> areas = new LinkedHashMap<>();
    private boolean loading;

    public JoiTemplatesPart(JoiDialog dialog) {
        this.dialog = dialog;
    }

    @Override
    public J_L caption() {
        return J_L.LABEL_TEMPLATES;
    }

    @Override
    public Component create() {
        Span hint = new Span(loc.getValue(J_L.HELP_JOI_INHERITED));
        hint.addClassName(CssStyles.HINT_TEXT);
        VerticalLayout layout = new VerticalLayout(hint);
        layout.setWidthFull();
        for (PromptField field : promptFields.all()) {
            TextAreaPopoverComponent area = PromptAreas.create(loc, loc.getValue(field.label()),
                    PromptAreas.TEMPLATE_HEIGHT, field.dataClass(), null);
            area.addValueChangeListener(e -> {
                if (!loading) {
                    save(field);
                }
            });
            areas.put(field, area);
            layout.add(area);
            if (field == JoiPromptField.MASTER_TEMPLATE) {
                Span help = new Span(loc.getValue(J_L.HELP_MASTER_TEMPLATE));
                help.addClassName(CssStyles.HINT_TEXT);
                Button preview = new Button(loc.getValue(J_L.LABEL_PREVIEW_SYSTEM_PROMPT), Solid.EYE.create(), e -> preview());
                preview.setThemeName("tertiary");
                layout.add(help, preview);
            }
        }
        layout.addClassName(CssStyles.FORM_PADDING_BOTTOM);
        // the prompts are taller than the dialog, which doesn't scroll
        Scroller scroller = new Scroller(layout, Scroller.ScrollDirection.VERTICAL);
        scroller.setSizeFull();
        return scroller;
    }

    @Override
    public void load(Joi joi) throws Exception {
        loading = true;
        try {
            for (Map.Entry<PromptField, TextAreaPopoverComponent> entry : areas.entrySet()) {
                PromptField field = entry.getKey();
                TextAreaPopoverComponent area = entry.getValue();
                area.setValue(StringUtils.defaultString(field.of(joi)));
                // what an empty one stands for: the user's, else the built-in one
                PromptAreas.showDefault(loc, area, field.dataClass(), personaService.resolve(field));
            }
        } finally {
            loading = false;
        }
    }

    private void save(PromptField field) {
        TextAreaPopoverComponent area = areas.get(field);
        try {
            if (StringUtils.isNotBlank(area.getValue())) {
                TemplateService.ValidationResult result = templateService.isValidTemplate(area.getValue(), field.templateName(),
                        field.dataClass());
                if (!result.isValid()) {
                    Notification.error(loc.getValue(J_L.MSG_TEMPLATE_INVALID).formatted(result.errorMessage()));
                    return;
                }
                TemplateHints.showWarnings(loc, area, result);
            } else {
                TemplateHints.showWarnings(loc, area, null);
            }
            String value = area.getValue();
            dialog.save(joi -> field.setOf(joi, value));
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void preview() {
        try {
            String template = areas.get(JoiPromptField.MASTER_TEMPLATE).getValue();
            // her own names and personality (the About tab), and her template as it is in the area
            SystemPromptPreviewDialog preview = new SystemPromptPreviewDialog(dialog.getJoi(), template);
            preview.create();
            preview.open();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** The area of a prompt, for tests. */
    public TextAreaPopoverComponent getArea(PromptField field) {
        return areas.get(field);
    }
}
