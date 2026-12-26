package com.github.enerccio.joi.ui.dialogs.joi;

import com.github.enerccio.joi.domain.animations.AnimationFolder.Kind;
import com.github.enerccio.joi.domain.animations.AnimationFolders;
import com.github.enerccio.joi.domain.service.AnimationFolderService;
import com.github.enerccio.joi.domain.animations.AnimationRoles;
import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.StanceService;
import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.Scroller;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * The Animations tab of the Joi dialog: the animations of the user's library she plays in her states: asleep, falling
 * asleep, waking up, the idle ones while she waits and the talking ones while she speaks (a node picks one of a list
 * at a time). Stored on her ({@link AnimationRoles}) as they are chosen. A node plays them from her body's
 * {@code .joia}, so a body that plays only some animations needs these among them. Above them her stance, the
 * animation she holds now ({@link StanceService}), with a button that ends it.
 */
@Configurable
public class JoiAnimationsPart implements JoiDialogPart {

    @Autowired
    private Localization loc;

    @Autowired
    private AnimationPackService packService;

    @Autowired
    private AnimationFolderService folderService;

    @Autowired
    private StanceService stanceService;

    private final JoiDialog dialog;
    private final Map<String, AnimationPack> library = new LinkedHashMap<>();
    /** The label of each animation: the path of its folder before its name. */
    private final Map<String, String> labels = new LinkedHashMap<>();
    private ComboBox<String> sleeping;
    private ComboBox<String> fallingAsleep;
    private ComboBox<String> wakingUp;
    private MultiSelectComboBox<String> idle;
    private MultiSelectComboBox<String> talking;
    private Span empty;
    private Span stance;
    private Button endStance;
    /** Set while the fields are filled, so nothing is stored. */
    private boolean filling;

    public JoiAnimationsPart(JoiDialog dialog) {
        this.dialog = dialog;
    }

    @Override
    public J_L caption() {
        return J_L.LABEL_JOI_ANIMATIONS;
    }

    @Override
    public Component create() {
        Span hint = new Span(loc.getValue(J_L.MSG_JOI_ANIMATIONS_HINT));
        hint.addClassName(CssStyles.HINT_TEXT);
        empty = new Span(loc.getValue(J_L.MSG_NO_ANIMATIONS_YET));
        empty.addClassName(CssStyles.HINT_TEXT);
        sleeping = single(J_L.LABEL_ANIMATION_SLEEPING, AnimationRoles::withSleeping);
        fallingAsleep = single(J_L.LABEL_ANIMATION_FALLING_ASLEEP, AnimationRoles::withFallingAsleep);
        wakingUp = single(J_L.LABEL_ANIMATION_WAKING_UP, AnimationRoles::withWakingUp);
        idle = several(J_L.LABEL_ANIMATION_IDLE, J_L.MSG_ANIMATION_IDLE_HINT, AnimationRoles::withIdle);
        talking = several(J_L.LABEL_ANIMATION_TALKING, J_L.MSG_ANIMATION_TALKING_HINT, AnimationRoles::withTalking);
        stance = new Span();
        endStance = new Button(loc.getValue(J_L.LABEL_END_STANCE), Solid.STOP.create(), e -> endStance());
        HorizontalLayout stanceRow = new HorizontalLayout(stance, endStance);
        stanceRow.addClassName(JoiCssStyles.JOI_STANCE);
        VerticalLayout layout = new VerticalLayout(hint, stanceRow, empty, sleeping, fallingAsleep, wakingUp, idle, talking);
        layout.addClassName(JoiCssStyles.JOI_ANIMATIONS);
        // taller than a small dialog, which doesn't scroll
        Scroller scroller = new Scroller(layout, Scroller.ScrollDirection.VERTICAL);
        scroller.setSizeFull();
        return scroller;
    }

    /** The user ends her stance: she is told, her nodes go back to idle and talking. */
    private void endStance() {
        try {
            stanceService.end(dialog.getJoi(), true, null);
            showStance();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void showStance() throws Exception {
        AnimationPack current = stanceService.current(dialog.getJoi());
        stance.setText(current == null ? loc.getValue(J_L.MSG_JOI_NO_STANCE)
                : String.format(loc.getValue(J_L.MSG_JOI_STANCE), name(current.getUuid()).isEmpty() ? current.getName() : name(current.getUuid())));
        endStance.setVisible(current != null);
    }

    private ComboBox<String> single(J_L label, BiFunction<AnimationRoles, String, AnimationRoles> set) {
        ComboBox<String> field = new ComboBox<>(loc.getValue(label));
        field.setItemLabelGenerator(this::name);
        field.setClearButtonVisible(true);
        field.setWidthFull();
        field.addValueChangeListener(e -> store(roles -> set.apply(roles, e.getValue())));
        return field;
    }

    private MultiSelectComboBox<String> several(J_L label, J_L hint, BiFunction<AnimationRoles, List<String>, AnimationRoles> set) {
        MultiSelectComboBox<String> field = new MultiSelectComboBox<>(loc.getValue(label));
        field.setItemLabelGenerator(this::name);
        field.setClearButtonVisible(true);
        field.setHelperText(loc.getValue(hint));
        field.setWidthFull();
        field.addValueChangeListener(e -> store(roles -> set.apply(roles, ordered(e.getValue()))));
        return field;
    }

    /** The chosen ones in the order of the library (by folder and name). */
    private List<String> ordered(Set<String> chosen) {
        return library.keySet().stream().filter(chosen::contains).toList();
    }

    private String name(String uuid) {
        String label = uuid == null ? null : labels.get(uuid);
        return label == null ? "" : label;
    }

    private void store(java.util.function.UnaryOperator<AnimationRoles> change) {
        if (filling) {
            return;
        }
        Set<String> existing = Set.copyOf(library.keySet());
        dialog.save(joi -> joi.setAnimationRoleSet(change.apply(joi.animationRoleSet().existing(existing))));
    }

    @Override
    public void load(Joi joi) throws Exception {
        library.clear();
        labels.clear();
        AnimationFolders folders = folderService.tree(Kind.ANIMATIONS);
        for (AnimationPack pack : folderService.animationsByPath()) {
            library.put(pack.getUuid(), pack);
            labels.put(pack.getUuid(), folders.label(pack.getFolder(), StringUtils.defaultIfBlank(pack.getName(), "?")));
        }
        AnimationRoles roles = joi.animationRoleSet().existing(library.keySet());
        filling = true;
        try {
            List<String> uuids = List.copyOf(library.keySet());
            for (ComboBox<String> field : List.of(sleeping, fallingAsleep, wakingUp)) {
                field.setItems(uuids);
                field.setEnabled(!uuids.isEmpty());
            }
            idle.setItems(uuids);
            talking.setItems(uuids);
            idle.setEnabled(!uuids.isEmpty());
            talking.setEnabled(!uuids.isEmpty());
            sleeping.setValue(roles.sleeping());
            fallingAsleep.setValue(roles.fallingAsleep());
            wakingUp.setValue(roles.wakingUp());
            idle.setValue(Set.copyOf(roles.idle()));
            talking.setValue(Set.copyOf(roles.talking()));
            empty.setVisible(uuids.isEmpty());
            showStance();
        } finally {
            filling = false;
        }
    }

    @Override
    public void shown() throws Exception {
        // animations may have been made since the dialog opened
        load(dialog.getJoi());
    }

    /** The fields, for tests: asleep, falling asleep, waking up. */
    public List<ComboBox<String>> getSingleFields() {
        return List.of(sleeping, fallingAsleep, wakingUp);
    }

    /** Her stance as shown and its End button, for tests. */
    public Span getStanceText() {
        return stance;
    }

    public Button getEndStanceButton() {
        return endStance;
    }

    /** The idle and talking fields, for tests. */
    public List<MultiSelectComboBox<String>> getListFields() {
        return List.of(idle, talking);
    }
}
