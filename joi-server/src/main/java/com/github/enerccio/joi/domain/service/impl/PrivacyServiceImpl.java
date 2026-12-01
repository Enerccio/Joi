package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.PrivacyNotes;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.domain.components.TextModelTypes;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.service.PrivacyService;
import com.github.enerccio.joi.domain.service.StanceService;
import com.github.enerccio.joi.domain.templates.PrivacyTemplateData;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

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
        AI chat = chatService.chatModel(joi);
        if (PrivateModel.is(chat)) {
            return chat;
        }
        return first(aiService.findAllForUser(), TextLLMType.CHAT);
    }

    @Override
    public AI privateModel(Joi joi, AI preferred) throws Exception {
        if (PrivateModel.is(preferred)) {
            return preferred;
        }
        List<AI> ais = aiService.findAllForUser();
        for (TextLLMType type : new TextLLMType[]{TextLLMType.SUMMARY, TextLLMType.AUXILIARY, TextLLMType.CHAT, TextLLMType.DEEP_REASONING}) {
            AI ai = first(ais, type);
            if (ai != null) {
                return ai;
            }
        }
        return null;
    }

    @Override
    public AI privateDescriber(Joi joi) throws Exception {
        Joi fresh = joiService.find(joi.getId());
        var setting = personaService.getUserSetting();
        Long reasoning = fresh != null && fresh.getReasoningModel() != null ? fresh.getReasoningModel() : setting.getReasoningModel();
        Long chat = fresh != null && fresh.getChatModel() != null ? fresh.getChatModel() : setting.getChatModel();
        List<AI> ais = aiService.findAllForUser().stream().filter(ai -> !ai.isDeleted() && PrivateModel.is(ai) && ai.isMultimodal()).toList();
        for (Long id : new Long[]{reasoning, chat}) {
            for (AI ai : ais) {
                if (id != null && id.equals(ai.getId())) {
                    return ai;
                }
            }
        }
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
