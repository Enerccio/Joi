package com.github.enerccio.joi.domain.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.PrivacyService;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

/**
 * Her function that turns privacy mode on or off when the user asks ({@code set_privacy_mode}, see {@code DESIGN.md} → Privacy mode).
 * Offered in every turn, so the list of her functions stays the same and the model server's cache of the prompt holds. It applies from
 * her next turn: this one was asked for, and goes on, on the model it began on.
 */
public class PrivacyTools implements InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(PrivacyTools.class);

    public static final String SET_PRIVACY_MODE = "set_privacy_mode";

    @Autowired
    private ChatService chatService;

    @Autowired
    private PrivacyService privacyService;

    private final ObjectMapper jackson = new ObjectMapper();
    private Registration registration;

    @Override
    public void afterPropertiesSet() {
        registration = chatService.addEventListener(TurnEvents.COLLECT_TOOLS, (event, chain) -> {
            try {
                event.setFunctions(event.getFunctions().and(FunctionSet.bind(List.of(setPrivacyMode(event.getJoi())), this)));
            } catch (Exception e) {
                log.warn("The privacy function could not be offered: {}", e.getMessage(), e);
            }
            chain.next();
        });
    }

    @Override
    public void destroy() {
        if (registration != null) {
            registration.unregister();
        }
    }

    private FunctionDefinition setPrivacyMode(Joi joi) {
        ObjectNode schema = jackson.createObjectNode();
        schema.put("type", "object");
        schema.putObject("properties").putObject("on").put("type", "boolean")
                .put("description", "true to turn privacy mode on, false to turn it off.");
        schema.putArray("required").add("on");
        return FunctionDefinition.dynamic(SET_PRIVACY_MODE, "Turns privacy mode on or off, only when the user asks for it (\"let's go "
                + "private\", \"privacy mode off\"). While it is on, what is said stays in the house: you run on a model on the user's own "
                + "network, the conversation is kept private, and what you remember then is private. It applies from your next reply.",
                schema, (continuation, arguments) -> {
                    Object value = arguments == null ? null : arguments.get("on");
                    Boolean on = value instanceof Boolean b ? b : value instanceof String text && ("true".equalsIgnoreCase(text.strip())
                            || "false".equalsIgnoreCase(text.strip())) ? Boolean.valueOf(text.strip()) : null;
                    if (on == null) {
                        continuation.fail("Say on: true or false");
                        return;
                    }
                    try {
                        boolean changed = privacyService.set(joi, on, PrivacyService.By.HER, null);
                        continuation.complete(!changed ? "Privacy mode was " + (on ? "on" : "off") + " already."
                                : on ? "Privacy mode is on from your next reply." : "Privacy mode is off from your next reply.");
                    } catch (IllegalStateException e) {
                        continuation.fail(e.getMessage());
                    } catch (Exception e) {
                        log.warn("She could not switch privacy mode: {}", e.getMessage(), e);
                        continuation.fail("It failed: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
                    }
                });
    }
}
