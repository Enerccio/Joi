package com.github.enerccio.joi.domain.chat.turn.impl;

import com.github.enerccio.joi.domain.chat.turn.TurnController;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.chat.turn.TurnStepBase;
import com.github.enerccio.joi.domain.chat.turn.TurnStepType;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.MemoryService;
import com.github.enerccio.joi.domain.service.SummarizerService;
import com.github.enerccio.joi.domain.service.PrivacyService;
import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnProperties;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.joi.domain.templates.ChatTemplateData;
import com.github.enerccio.joi.tts.model.Actor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

/** Her as she is now, today's mood and the data of her system prompt: her node, her body, her voice. */
public class PrepareStep extends TurnStepBase {

    @Autowired
    private JoiService joiService;

    @Autowired
    private BodyService bodyService;

    @Autowired
    private com.github.enerccio.joi.domain.service.ProfileService profileService;

    @Autowired
    private MemoryService memoryService;

    @Autowired
    private SummarizerService summarizerService;

    @Autowired
    private PrivacyService privacyService;

    /** How many memories her prompt recalls at most. */
    private static final int MEMORIES = 20;

    @Override
    protected void onStep(TurnController controller) throws Exception {
        controller.emitEvent(TurnEvents.BEFORE_PREPARE, () -> {
            Joi joi = joiService.find(controller.getJoi().getId());
            controller.setJoi(joi);
            // privacy mode is read when the turn begins, not when it was asked for: a turn before it in line may have switched it
            boolean secret = joi.isPrivacyMode();
            controller.getProperties().put(TurnProperties.PRIVATE, secret);
            if (secret && !PrivateModel.is(controller.getAi())) {
                AI model = privacyService.privateChatModel(joi);
                if (model == null) {
                    throw new ChatService.NoModelException("Privacy mode is on and there is no private chat model: mark a model that runs "
                            + "on your own network Private and Chat in the Models tab, or turn privacy mode off");
                }
                controller.setAi(model);
            }
            // private memories and the full texts of the summaries only in a private turn: outside one her reply is public
            boolean local = secret && PrivateModel.is(controller.getAi());
            controller.setMood(chatService.todaysMood(joi));

            ChatTemplateData data = new ChatTemplateData();
            data.setNode(StringUtils.defaultIfBlank(controller.getInput().node(), null));
            // she is in the profile of the node that talks to her; when it is another one than her last turn was in, she is told
            String profile = controller.getInput().profile();
            String last = profileService.last(joi);
            // a private turn reads the private descriptions of her body where the user wrote them
            data.setBody(bodyService.prompt(joi, profile, last, local));
            String state = bodyService.state(joi, profile, last, local);
            if (state != null) {
                controller.getProperties().put(TurnProperties.BODY_STATE, state);
            }
            if (!com.github.enerccio.joi.domain.bodies.Profiles.idOf(profile).equals(last)) {
                profileService.used(joi, profile);
            }
            data.setMemories(memoryService.important(joi, MEMORIES, local));
            data.setSummaries(summarizerService.prompt(joi, local));
            data.setPrivacy(privacyService.prompt(joi));
            Actor voice = chatService.ttsModel(joi) == null ? null : chatService.voiceActor(joi);
            data.setVoice(voice == null ? null : StringUtils.defaultIfBlank(voice.getDescription(), null));
            controller.setTemplateData(data);
            controller.emitEvent(TurnEvents.AFTER_TEMPLATE_DATA, controller::next);
        });
    }

    @Override
    public TurnStepType getType() {
        return TurnStepType.PREPARE;
    }
}
