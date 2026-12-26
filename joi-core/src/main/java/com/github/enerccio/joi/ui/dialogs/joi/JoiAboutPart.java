package com.github.enerccio.joi.ui.dialogs.joi;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.joi.domain.persona.Mood;
import com.github.enerccio.joi.domain.persona.Personality;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.service.TtsService;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.tts.model.Actor;
import com.github.enerccio.joi.tts.model.TtsModel;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.widgets.RoleModels;
import com.github.enerccio.joi.ui.widgets.SummaryFields;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasValue;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.Scroller;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.textfield.TextField;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The About tab of a {@link JoiDialog}: her name, what she calls the user, her personality, the models of her roles and
 * her voice. Each change is stored at once; a change of her name, the user's name or her personality is also queued as
 * an event for her, once she has chatted ({@link JoiService#saveAbout}). An empty field uses the user's setting, shown
 * greyed out.
 */
@Configurable
public class JoiAboutPart implements JoiDialogPart {

    @Autowired
    private Localization loc;

    @Autowired
    private JoiService joiService;

    @Autowired
    private PersonaService personaService;

    @Autowired
    private ChatService chatService;

    @Autowired
    private AIService aiService;

    @Autowired
    private TtsService ttsService;

    private final JoiDialog dialog;

    private TextField nameField;
    private TextField userNameField;
    private Select<Personality> personalitySelect;
    private Select<Mood> moodSelect;
    private final Map<TextLLMType, ComboBox<AI>> modelBoxes = new LinkedHashMap<>();
    /** The model of each role in privacy mode, beside the model of the role. */
    private final Map<TextLLMType, ComboBox<AI>> privateBoxes = new LinkedHashMap<>();
    private Select<TtsModel> ttsModelSelect;
    private Select<Actor> voiceActorSelect;
    private SummaryFields summaryFields;
    /** Her persona as stored last: what a change is compared with. */
    private JoiService.Persona before;
    /** True while {@link #load} fills the fields: their changes are not the user's. */
    private boolean loading;

    public JoiAboutPart(JoiDialog dialog) {
        this.dialog = dialog;
    }

    @Override
    public J_L caption() {
        return J_L.LABEL_ABOUT;
    }

    @Override
    public Component create() {
        nameField = new TextField(loc.getValue(J_L.LABEL_ASSISTANT_NAME));
        userNameField = new TextField(loc.getValue(J_L.LABEL_USER_NAME));
        userNameField.setHelperText(loc.getValue(J_L.HELP_USER_NAME));

        personalitySelect = new Select<>();
        personalitySelect.setLabel(loc.getValue(J_L.LABEL_PERSONALITY));
        personalitySelect.setItemLabelGenerator(p -> p == null ? "" : p.name());
        personalitySelect.setEmptySelectionAllowed(true);
        personalitySelect.setHelperText(loc.getValue(J_L.HELP_PERSONALITY));

        moodSelect = new Select<>();
        moodSelect.setLabel(loc.getValue(J_L.LABEL_TODAYS_MOOD));
        moodSelect.setItemLabelGenerator(m -> m == null ? "" : m.name());
        moodSelect.setHelperText(loc.getValue(J_L.HELP_TODAYS_MOOD));
        // her mood is not a part of her persona: a change is told to her (and her nodes) as it is made
        moodSelect.addValueChangeListener(e -> {
            if (!loading && e.getValue() != null) {
                try {
                    chatService.changeMood(dialog.getJoi(), e.getValue().key(), true);
                } catch (Exception ex) {
                    UIUtils.internalServerError(loc, ex);
                }
            }
        });

        modelBoxes.put(TextLLMType.CHAT, modelBox(J_L.LABEL_CHAT_MODEL));
        modelBoxes.put(TextLLMType.DEEP_REASONING, modelBox(J_L.LABEL_REASONING_MODEL));
        modelBoxes.put(TextLLMType.AUXILIARY, modelBox(J_L.LABEL_AUXILIARY_MODEL));
        privateBoxes.put(TextLLMType.CHAT, privateBox(J_L.LABEL_PRIVATE_CHAT_MODEL));
        privateBoxes.put(TextLLMType.DEEP_REASONING, privateBox(J_L.LABEL_PRIVATE_REASONING_MODEL));
        privateBoxes.put(TextLLMType.AUXILIARY, privateBox(J_L.LABEL_PRIVATE_AUXILIARY_MODEL));

        ttsModelSelect = new Select<>();
        ttsModelSelect.setLabel(loc.getValue(J_L.LABEL_TTS_MODEL));
        ttsModelSelect.setItemLabelGenerator(model -> model == null ? "" : model.getName());
        ttsModelSelect.setEmptySelectionAllowed(true);

        voiceActorSelect = new Select<>();
        voiceActorSelect.setLabel(loc.getValue(J_L.LABEL_VOICE_ACTOR));
        voiceActorSelect.setItemLabelGenerator(actor -> actor == null ? "" : actor.getName());
        voiceActorSelect.setEmptySelectionAllowed(true);

        summaryFields = new SummaryFields().create();

        Span inherited = new Span(loc.getValue(J_L.HELP_JOI_INHERITED));
        inherited.addClassName(CssStyles.HINT_TEXT);
        Span events = new Span(loc.getValue(J_L.HELP_JOI_PERSONA_EVENTS));
        events.addClassName(CssStyles.HINT_TEXT);

        FormLayout form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1), new FormLayout.ResponsiveStep("40em", 2));
        form.add(nameField, userNameField, personalitySelect, moodSelect);
        form.setColspan(personalitySelect, 2);
        form.setColspan(moodSelect, 2);
        // each role beside its model in privacy mode
        modelBoxes.forEach((type, box) -> form.add(box, privateBoxes.get(type)));
        form.add(ttsModelSelect, voiceActorSelect);
        summaryFields.addTo(form);
        form.addClassName(CssStyles.FORM_PADDING_BOTTOM);

        for (HasValue<?, ?> field : fields()) {
            field.addValueChangeListener(e -> {
                if (!loading) {
                    save();
                }
            });
        }

        VerticalLayout layout = new VerticalLayout(inherited, events, form);
        layout.setWidthFull();
        // taller than a small dialog, which doesn't scroll
        Scroller scroller = new Scroller(layout, Scroller.ScrollDirection.VERTICAL);
        scroller.setSizeFull();
        return scroller;
    }

    private ComboBox<AI> privateBox(J_L label) {
        ComboBox<AI> box = modelBox(label);
        box.setHelperText(loc.getValue(J_L.HELP_PRIVATE_ROLE_MODEL));
        box.addClassName(com.github.enerccio.joi.ui.JoiCssStyles.PRIVATE_VERSION);
        return box;
    }

    private ComboBox<AI> modelBox(J_L label) {
        ComboBox<AI> box = new ComboBox<>(loc.getValue(label));
        box.setItemLabelGenerator(AI::getName);
        box.setClearButtonVisible(true);
        box.setHelperText(loc.getValue(J_L.HELP_CHAT_MODEL));
        return box;
    }

    private List<HasValue<?, ?>> fields() {
        List<HasValue<?, ?>> fields = new ArrayList<>(List.of(nameField, userNameField, personalitySelect));
        fields.addAll(modelBoxes.values());
        fields.addAll(privateBoxes.values());
        fields.addAll(List.of(ttsModelSelect, voiceActorSelect));
        fields.addAll(summaryFields.fields());
        return fields;
    }

    /** Puts the cursor into the name when the dialog opens. */
    public void focus(Dialog dialog) {
        DialogFocus.onOpen(dialog, nameField);
    }

    @Override
    public void load(Joi joi) throws Exception {
        loading = true;
        try {
            JoiUserSetting setting = personaService.getUserSetting();
            nameField.setValue(StringUtils.defaultString(joi.getAssistantName()));
            nameField.setPlaceholder(personaService.assistantName());
            userNameField.setValue(StringUtils.defaultString(joi.getUserName()));
            userNameField.setPlaceholder(personaService.userName());

            List<Personality> personalities = personaService.personalities();
            personalitySelect.setItems(personalities);
            Personality inherited = personaService.currentPersonality();
            inheritedChoice(personalitySelect, inherited == null ? "" : inherited.name());
            personalitySelect.setValue(find(personalities, Personality::key, joi.getPersonality()));

            List<Mood> moods = personaService.moods();
            moodSelect.setItems(moods);
            moodSelect.setValue(find(moods, Mood::key, joi.getMood()));

            List<AI> ais = aiService.findAllForUser();
            fillModel(TextLLMType.CHAT, ais, joi.getChatModel(), setting.getChatModel());
            fillModel(TextLLMType.DEEP_REASONING, ais, joi.getReasoningModel(), setting.getReasoningModel());
            fillModel(TextLLMType.AUXILIARY, ais, joi.getAuxiliaryModel(), setting.getAuxiliaryModel());
            for (TextLLMType type : privateBoxes.keySet()) {
                ComboBox<AI> box = privateBoxes.get(type);
                RoleModels.fillPrivate(box, ais, type, RoleModels.privateOf(joi, type));
                AI ofUser = RoleModels.find(ais, RoleModels.privateOf(setting, type));
                box.setPlaceholder(ofUser == null ? "" : ofUser.getName());
            }

            List<TtsModel> ttsModels = ttsService.models();
            ttsModelSelect.setItems(ttsModels);
            TtsModel userTts = find(ttsModels, TtsModel::getId, setting.getTtsModel());
            inheritedChoice(ttsModelSelect, userTts == null ? "" : userTts.getName());
            ttsModelSelect.setValue(find(ttsModels, TtsModel::getId, joi.getTtsModel()));

            List<Actor> actors = ttsService.actors();
            voiceActorSelect.setItems(actors);
            Actor userActor = find(actors, Actor::getId, setting.getVoiceActor());
            inheritedChoice(voiceActorSelect, userActor == null ? "" : userActor.getName());
            voiceActorSelect.setValue(find(actors, Actor::getId, joi.getVoiceActor()));

            summaryFields.load(joi, setting, ais, RoleModels.find(ais, joi.getChatModel() != null ? joi.getChatModel() : setting.getChatModel()));

            before = joiService.persona(joi);
        } finally {
            loading = false;
        }
    }

    /** No choice of hers: what the user's setting chose, greyed out in the field and named in the list. */
    private static void inheritedChoice(Select<?> select, String inherited) {
        select.setPlaceholder(inherited);
        select.setEmptySelectionCaption(inherited);
    }

    private void fillModel(TextLLMType type, List<AI> ais, Long own, Long ofUser) {
        ComboBox<AI> box = modelBoxes.get(type);
        RoleModels.fill(box, ais, type, own);
        AI inherited = RoleModels.find(ais, ofUser);
        box.setPlaceholder(inherited == null ? "" : inherited.getName());
    }

    private static <T> T find(List<T> items, Function<T, String> id, String wanted) {
        return wanted == null ? null : items.stream().filter(item -> wanted.equals(id.apply(item))).findFirst().orElse(null);
    }

    private void save() {
        dialog.saveAbout(before, joi -> {
            joi.setAssistantName(StringUtils.defaultIfBlank(nameField.getValue().strip(), null));
            joi.setUserName(StringUtils.defaultIfBlank(userNameField.getValue().strip(), null));
            joi.setPersonality(personalitySelect.getValue() == null ? null : personalitySelect.getValue().key());
            joi.setChatModel(idOf(modelBoxes.get(TextLLMType.CHAT).getValue()));
            joi.setReasoningModel(idOf(modelBoxes.get(TextLLMType.DEEP_REASONING).getValue()));
            joi.setAuxiliaryModel(idOf(modelBoxes.get(TextLLMType.AUXILIARY).getValue()));
            privateBoxes.forEach((type, box) -> RoleModels.setPrivate(joi, type, box.getValue()));
            joi.setTtsModel(ttsModelSelect.getValue() == null ? null : ttsModelSelect.getValue().getId());
            joi.setVoiceActor(voiceActorSelect.getValue() == null ? null : voiceActorSelect.getValue().getId());
            summaryFields.save(joi);
        });
        try {
            before = joiService.persona(dialog.getJoi());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private static Long idOf(AI ai) {
        return ai == null ? null : ai.getId();
    }

    // for tests

    public TextField getNameField() {
        return nameField;
    }

    public TextField getUserNameField() {
        return userNameField;
    }

    public Select<Mood> getMoodSelect() {
        return moodSelect;
    }

    public Select<Personality> getPersonalitySelect() {
        return personalitySelect;
    }

    public SummaryFields getSummaryFields() {
        return summaryFields;
    }

    public ComboBox<AI> getPrivateBox(TextLLMType type) {
        return privateBoxes.get(type);
    }

    public ComboBox<AI> getModelBox(TextLLMType type) {
        return modelBoxes.get(type);
    }
}
