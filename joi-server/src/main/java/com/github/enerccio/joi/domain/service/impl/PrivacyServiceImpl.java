package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.PrivacyNotes;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.domain.components.TextModelTypes;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.settings.JoiUserSetting;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.service.PrivacyService;
import com.github.enerccio.joi.domain.service.StanceService;
import com.github.enerccio.joi.domain.service.SummarizerService;
import com.github.enerccio.joi.domain.templates.PrivacyTemplateData;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * {@link PrivacyService}: the switch is {@code Joi.privacySince}, written through {@code JoiService.update} so a change of anything else
 * meanwhile is kept.
 */
public class PrivacyServiceImpl implements PrivacyService {

    private static final Logger log = LoggerFactory.getLogger(PrivacyServiceImpl.class);

    /** The kinds of the notes in the conversation. */
    public static final String ENTERED = "privacy.entered";
    public static final String LEFT = "privacy.left";

    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private NodeService nodeService;
    @Autowired
    private PersonaService personaService;
    @Autowired
    private AIService aiService;
    @Autowired
    private StanceService stanceService;
    // the summarizer uses this one
    @Autowired
    @Lazy
    private SummarizerService summarizerService;

    private final Map<Long, List<Consumer<Boolean>>> watchers = new ConcurrentHashMap<>();

    @Override
    public boolean set(Joi joi, boolean on, By by, String node) throws Exception {
        Joi stored = joiService.find(joi.getId());
        if (stored == null || stored.isDeleted()) {
            throw new IllegalArgumentException("No such assistant");
        }
        if (stored.isPrivacyMode() == on) {
            joi.setPrivacySince(stored.getPrivacySince());
            return false;
        }
        if (on && privateChatModel(stored) == null) {
            throw new IllegalStateException("Privacy mode needs a private chat model: mark a model that runs on your own network Private "
                    + "and Chat in the Models tab");
        }
        Date since = on ? AppClock.now() : null;
        joiService.update(stored, s -> s.setPrivacySince(since));
        stored.setPrivacySince(since);
        joi.setPrivacySince(since);
        String who = switch (by) {
            case USER -> "the user";
            case NODE -> "the user on " + StringUtils.defaultIfBlank(node, "a node");
            case HER -> joiService.name(stored) + " at the user's request";
        };
        chatService.log(stored, on ? ENTERED : LEFT, on
                ? "Privacy mode is on (turned on by " + who + "): what is said now is private, her turns run on a private model."
                : "Privacy mode is off (turned off by " + who + ").");
        if (!on) {
            // a private stance is not hers outside privacy mode: she would hold what she does not know
            var stance = stanceService.current(stored);
            if (stance != null && stance.isPrivate()) {
                stanceService.end(stored, false, "privacy mode was turned off");
            }
        }
        nodeService.privacy(stored);
        // her turns now run on another chat model (the private one, whose context is often much shorter, or back): when her history
        // would not fit it, it is summarized now, not in the user's next turn (the minute's look would only come later)
        summarizerService.check(stored);
        for (Consumer<Boolean> watcher : watchers.getOrDefault(stored.getId(), List.of())) {
            try {
                watcher.accept(on);
            } catch (RuntimeException e) {
                log.warn("A watcher of privacy mode failed: {}", e.getMessage());
            }
        }
        return true;
    }

    @Override
    public AI turnModel(Joi joi) throws Exception {
        return joi.isPrivacyMode() ? privateChatModel(joi) : chatService.chatModel(joi);
    }

    @Override
    public AI privateChatModel(Joi joi) throws Exception {
        return privateRole(joi, TextLLMType.CHAT);
    }

    @Override
    public AI privateRole(Joi joi, TextLLMType role) throws Exception {
        Joi fresh = joi.getId() == null ? joi : joiService.find(joi.getId());
        if (fresh == null) {
            fresh = joi;
        }
        JoiUserSetting setting = personaService.getUserSetting();
        List<AI> ais = aiService.findAllForUser();
        for (TextLLMType type = role; type != null; type = fallback(type)) {
            AI chosen = usable(ais, own(fresh, type, true), own(setting, type, true));
            if (chosen != null) {
                return chosen;
            }
            AI normal = type == TextLLMType.CHAT ? chatService.chatModel(fresh) : find(ais, own(fresh, type, false), own(setting, type, false));
            if (PrivateModel.is(normal) && !normal.isDeleted()) {
                return normal;
            }
            AI marked = first(ais, type);
            if (marked != null) {
                return marked;
            }
        }
        return null;
    }

    /** The role a role falls back to when it has no model, as outside privacy mode; null for none. */
    private static TextLLMType fallback(TextLLMType role) {
        return switch (role) {
            case SUMMARY -> TextLLMType.AUXILIARY;
            case AUXILIARY -> TextLLMType.DEEP_REASONING;
            case DEEP_REASONING -> TextLLMType.CHAT;
            default -> null;
        };
    }

    /** The id of the model a link of the chain chose for the role, in privacy mode ({@code secret}) or not; null for none. */
    private static Long own(com.github.enerccio.joi.domain.persona.PersonaAttributes link, TextLLMType role, boolean secret) {
        return switch (role) {
            case CHAT -> secret ? link.getPrivateChatModel() : link.getChatModel();
            case DEEP_REASONING -> secret ? link.getPrivateReasoningModel() : link.getReasoningModel();
            case AUXILIARY -> secret ? link.getPrivateAuxiliaryModel() : link.getAuxiliaryModel();
            case SUMMARY -> secret ? link.getPrivateSummaryModel() : link.getSummaryModel();
        };
    }

    /** The model of the first id that names one of the user's models, null for none. */
    private static AI find(List<AI> ais, Long... ids) {
        for (Long id : ids) {
            if (id != null) {
                AI ai = ais.stream().filter(candidate -> id.equals(candidate.getId())).findFirst().orElse(null);
                if (ai != null) {
                    return ai;
                }
            }
        }
        return null;
    }

    /** As {@link #find}, only a model that is still marked private and not deleted. */
    private static AI usable(List<AI> ais, Long... ids) {
        for (Long id : ids) {
            AI ai = find(ais, id);
            if (ai != null && !ai.isDeleted() && PrivateModel.is(ai)) {
                return ai;
            }
        }
        return null;
    }

    @Override
    public AI privateModel(Joi joi, AI preferred) throws Exception {
        Joi fresh = joi.getId() == null ? joi : joiService.find(joi.getId());
        JoiUserSetting setting = personaService.getUserSetting();
        AI chosen = usable(aiService.findAllForUser(), own(fresh == null ? joi : fresh, TextLLMType.SUMMARY, true),
                own(setting, TextLLMType.SUMMARY, true));
        if (chosen != null) {
            return chosen;
        }
        if (PrivateModel.is(preferred) && !preferred.isDeleted()) {
            return preferred;
        }
        return privateRole(joi, TextLLMType.SUMMARY);
    }

    @Override
    public AI privateDescriber(Joi joi) throws Exception {
        for (TextLLMType role : new TextLLMType[]{TextLLMType.DEEP_REASONING, TextLLMType.CHAT}) {
            AI ai = privateRole(joi, role);
            if (ai != null && ai.isMultimodal()) {
                return ai;
            }
        }
        List<AI> ais = aiService.findAllForUser().stream().filter(ai -> !ai.isDeleted() && PrivateModel.is(ai) && ai.isMultimodal()).toList();
        return ais.isEmpty() ? null : ais.getFirst();
    }

    private static AI first(List<AI> ais, TextLLMType type) {
        return ais.stream().filter(ai -> !ai.isDeleted() && PrivateModel.is(ai) && TextModelTypes.get(ai).contains(type)).findFirst().orElse(null);
    }

    @Override
    public String prompt(Joi joi) throws Exception {
        if (!joi.isPrivacyMode()) {
            return null;
        }
        PrivacyTemplateData data = new PrivacyTemplateData();
        data.setAt(PrivacyNotes.moment(joi.getPrivacySince().toInstant()));
        return StringUtils.defaultIfBlank(personaService.render(joi, JoiPromptField.PRIVACY_PROMPT, data), null);
    }

    @Override
    public Registration watch(Joi joi, Consumer<Boolean> onChange) {
        List<Consumer<Boolean>> list = watchers.computeIfAbsent(joi.getId(), id -> new CopyOnWriteArrayList<>());
        list.add(onChange);
        return () -> list.remove(onChange);
    }
}
