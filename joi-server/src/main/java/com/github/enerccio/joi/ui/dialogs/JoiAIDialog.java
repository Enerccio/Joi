package com.github.enerccio.joi.ui.dialogs;

import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.components.CallTextGuard;
import com.github.enerccio.joi.domain.components.TextModelTypes;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.ui.dialogs.AIDialog;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.TabSheet;
import com.github.enerccio.llm.commons.CssStyles;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

/**
 * The platform's {@link AIDialog} for a text model, with Joi's settings of it: what the model is used for
 * ({@link TextLLMType}, several allowed), the private mark and the guard of calls written as text. The platform puts
 * them above its tabs, which leaves the tabs little room; here they move into a tab of their own, the first one and
 * shown first, so the top keeps only the name, the type and the sharing. They go into the AI's attributes
 * ({@link TextModelTypes}, {@link PrivateModel}, {@link CallTextGuard}) in the dialog's own save.
 */
@Configurable
public class JoiAIDialog extends AIDialog {

    private MultiSelectComboBox<TextLLMType> typesBox;
    private Checkbox guardBox;
    private Checkbox privateBox;

    public JoiAIDialog() {
        this(null);
    }

    public JoiAIDialog(AI ai) {
        super(ai);
    }

    @Override
    public void create() {
        super.create();
        TabSheet tabs = find(this, TabSheet.class);
        if (tabs == null) {
            // the platform changed its layout: the fields stay where it put them
            return;
        }
        FormLayout joi = new FormLayout();
        joi.setWidthFull();
        joi.addClassName(CssStyles.FORM_PADDING_BOTTOM);
        for (Component field : List.of(typesBox, privateBox, guardBox)) {
            field.removeFromParent();
            joi.add(field, 2);
        }
        tabs.add(new Tab(loc.getValue(J_L.LABEL_JOI_MODEL_SETTINGS)), joi, 0);
        tabs.setSelectedIndex(0);
    }

    /** The first component of the type under {@code root}, depth first; null for none. */
    private static <T extends Component> T find(Component root, Class<T> type) {
        for (Component child : root.getChildren().toList()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            T found = find(child, type);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Override
    protected List<Component> createApplicationFields(AI ai) {
        typesBox = new MultiSelectComboBox<>(loc.getValue(J_L.LABEL_USED_FOR));
        typesBox.setItems(TextLLMType.values());
        typesBox.setItemLabelGenerator(type -> loc.getValue(type.getLabel()));
        typesBox.setHelperText(loc.getValue(J_L.HELP_TEXT_LLM_TYPES));
        typesBox.setWidthFull();
        typesBox.setValue(TextModelTypes.get(ai));
        guardBox = new Checkbox(loc.getValue(J_L.LABEL_GUARD_CALL_TEXT), CallTextGuard.enabled(ai));
        guardBox.setHelperText(loc.getValue(J_L.HELP_GUARD_CALL_TEXT));
        privateBox = new Checkbox(loc.getValue(J_L.LABEL_PRIVATE_MODEL), PrivateModel.is(ai));
        privateBox.setHelperText(loc.getValue(J_L.HELP_PRIVATE_MODEL));
        return List.of(typesBox, guardBox, privateBox);
    }

    @Override
    protected void applyApplicationFields(AI ai) {
        TextModelTypes.set(ai, typesBox.getValue());
        CallTextGuard.set(ai, guardBox.getValue());
        PrivateModel.set(ai, privateBox.getValue());
    }

    /**
     * The multi-select of the types, for tests.
     */
    public MultiSelectComboBox<TextLLMType> getTypesBox() {
        return typesBox;
    }

    /** The tabs of the dialog, for tests. */
    public TabSheet getTabSheet() {
        return find(this, TabSheet.class);
    }

    /** The checkbox of the private mark, for tests. */
    public Checkbox getPrivateBox() {
        return privateBox;
    }

    /**
     * Selects the types, for tests.
     */
    public void selectTypes(TextLLMType... types) {
        typesBox.setValue(types.length == 0 ? EnumSet.noneOf(TextLLMType.class) : EnumSet.copyOf(Arrays.asList(types)));
    }
}
