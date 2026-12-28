package com.github.enerccio.joi.domain.extensions;

import com.github.enerccio.joi.domain.chat.turn.TurnEvent;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionHook;
import com.github.enerccio.joi.extensions.ExtensionPart;
import com.github.enerccio.joi.extensions.ExtensionSettings;
import com.github.enerccio.joi.extensions.ExtensionTask;
import com.github.enerccio.joi.extensions.ExtensionTool;
import com.github.enerccio.joi.extensions.JoiExtension;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.joi.extensions.ToolProvider;
import com.github.enerccio.llm.commons.domain.service.OsgiService;
import com.github.enerccio.llm.commons.extensions.ApplicationExtension;
import com.github.enerccio.joi.domain.events.AssistantEvents;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.tools.AssistantPromptField;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.domain.service.impl.NodeServiceImpl;
import com.github.enerccio.joi.domain.templates.ExtensionEventTemplateData;
import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.osgi.framework.Bundle;
import org.slf4j.Logger;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

/**
 * Hands the {@link JoiExtensionContext} to the extensions of Joi: when the platform's {@code OsgiService} reports that an extension
 * that is a {@link JoiExtension} was loaded, it calls {@code onJoiLoad}; before an unload, {@code onJoiUnload}. The platform's service
 * is not there in the tests (see {@code extensions-config.xml}), then nothing is reported, and {@link #load} / {@link #unload} are
 * what a test calls.
 */
public class JoiExtensionLoader implements OsgiService.ExtensionListener, InitializingBean, ApplicationContextAware {

    @Autowired(required = false)
    private OsgiService osgiService;

    @Autowired
    private JoiExtensions extensions;

    @Autowired
    private ExtensionSettingsService settingsService;

    @Autowired
    private JoiService joiService;

    @Autowired
    private UserService userService;

    @Autowired
    private NodeService nodeService;

    @Autowired
    private QueuedEventService queuedEventService;

    @Autowired
    private PersonaService personaService;

    @Autowired
    @org.springframework.context.annotation.Lazy
    private com.github.enerccio.joi.domain.service.AlertService alertService;

    private ApplicationContext applicationContext;

    /** The log of each loaded extension, for what Joi logs about it outside its calls (a hook that failed). */
    private final java.util.Map<String, Logger> loggers = new java.util.concurrent.ConcurrentHashMap<>();

    /** The kind of an extension's event, after {@code extension.<name>.}. */
    private static final Pattern EVENT_KIND = Pattern.compile("^[a-z0-9_]{1,40}$");

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    @Override
    public void afterPropertiesSet() {
        if (osgiService != null) {
            osgiService.addExtensionListener(this);
        }
    }

    @Override
    public void extensionLoaded(Bundle bundle, ApplicationExtension extension) {
        if (extension instanceof JoiExtension joiExtension) {
            load(joiExtension, bundle, logger(bundle));
        }
    }

    @Override
    public void extensionUnloaded(Bundle bundle, ApplicationExtension extension) {
        if (extension instanceof JoiExtension joiExtension) {
            unload(joiExtension, bundle, logger(bundle));
        }
    }

    private Logger logger(Bundle bundle) {
        return osgiService != null ? osgiService.createLogger(bundle) : org.slf4j.LoggerFactory.getLogger("extension." + bundle.getSymbolicName());
    }

    /** Calls {@code onJoiLoad}; an extension that fails has what it registered until then removed again. */
    public void load(JoiExtension extension, Bundle bundle, Logger log) {
        Context context = new Context(bundle.getSymbolicName(), log);
        loggers.put(context.owner(), log);
        try {
            extension.onJoiLoad(bundle, context);
        } catch (Throwable t) {
            log.error("The extension {} could not be loaded: {}", context.owner(), t.getMessage(), t);
            extensions.unregisterAll(context.owner());
        }
    }

    /** Calls {@code onJoiUnload}; what the extension registered is removed by the platform's service after it. */
    public void unload(JoiExtension extension, Bundle bundle, Logger log) {
        try {
            extension.onJoiUnload(bundle, new Context(bundle.getSymbolicName(), log));
        } catch (Throwable t) {
            log.warn("The extension {} did not unload cleanly: {}", bundle.getSymbolicName(), t.getMessage(), t);
        }
    }

    /** Runs the work in the request scope of the assistant's user. */
    private <T> T asUserOf(Joi joi, Callable<T> work) throws Exception {
        User owner = joi.getOwner() == null ? null : userService.find(joi.getOwner().getId());
        if (owner == null || owner.isDeleted()) {
            throw new IllegalStateException("The user of the assistant " + joi.getId() + " is gone");
        }
        try (ApiRequestAttributes attributes = new ApiRequestAttributes(owner, new SessionPoint());
             InRequestScope _ = new InRequestScope(attributes)) {
            return work.call();
        }
    }

    /**
     * A call of an extension's hook for an assistant ({@code /api/v1/hooks/<extension>/<name>/<her uuid>}), with no credentials: the hook
     * checks the call itself. Runs it in the request scope of her user; null when there is no such hook or assistant (the API answers
     * 404, the same for both). A hook that fails is logged in the extension's log and answered 500.
     */
    public ExtensionHook.Answer callHook(String owner, String name, String joiUuid, ExtensionHook.Call call) throws Exception {
        ExtensionHook hook = extensions.hook(owner, name);
        if (hook == null || StringUtils.isBlank(joiUuid)) {
            return null;
        }
        Long id = joiService.find(joiUuid);
        Joi joi = id == null ? null : joiService.find(id);
        if (joi == null || joi.isDeleted()) {
            return null;
        }
        // what the hook throws is kept apart from asUserOf's own refusal (her user is gone)
        Throwable[] failed = new Throwable[1];
        ExtensionHook.Answer answer;
        try {
            answer = asUserOf(joi, () -> {
                try {
                    return hook.handle(joi, call);
                } catch (Throwable t) {
                    failed[0] = t;
                    return null;
                }
            });
        } catch (IllegalStateException e) {
            return null;
        }
        if (failed[0] != null) {
            hookLog(owner).warn("The hook {} failed: {}", name, failed[0].getMessage(), failed[0]);
            return new ExtensionHook.Answer(500, "The hook failed");
        }
        return answer == null ? ExtensionHook.Answer.ok("") : answer;
    }

    private Logger hookLog(String owner) {
        Logger logger = loggers.get(owner);
        return logger != null ? logger : org.slf4j.LoggerFactory.getLogger("extension." + owner);
    }

    private final class Context implements JoiExtensionContext {

        private final String owner;
        private final Logger log;

        Context(String owner, Logger log) {
            this.owner = owner;
            this.log = log;
        }

        @Override
        public String owner() {
            return owner;
        }

        @Override
        public Logger log() {
            return log;
        }

        @Override
        public <T> T bean(Class<T> type) {
            try {
                return applicationContext.getBean(type);
            } catch (BeansException e) {
                throw new IllegalArgumentException("The server has no " + type.getName(), e);
            }
        }

        @Override
        public void offerTools(ToolProvider provider) {
            extensions.offerTools(owner, provider);
        }

        @Override
        public void keepResults(String... functions) {
            extensions.keepResults(owner, functions);
        }

        @Override
        public void addWorkspacePart(ExtensionPart part) {
            extensions.addPart(owner, part);
        }

        @Override
        public void onTurnEvent(TurnEvents event, TurnEvent listener) {
            extensions.onTurnEvent(owner, event, listener);
        }

        @Override
        public void declareTool(ExtensionTool tool) {
            extensions.declareTool(owner, tool);
        }

        @Override
        public void offerTask(ExtensionTask task) {
            extensions.offerTask(owner, task);
        }

        @Override
        public void declareSettings(ExtensionSettings settings) {
            extensions.declareSettings(owner, settings);
        }

        @Override
        public ExtensionConfig settings(Joi joi) throws Exception {
            return settingsService.resolve(joi, owner);
        }
    
        @Override
        public <T> T asUserOf(Joi joi, Callable<T> work) throws Exception {
            return JoiExtensionLoader.this.asUserOf(joi, work);
        }

        @Override
        public void addHook(ExtensionHook hook) {
            extensions.addHook(owner, hook);
        }

        @Override
        public String hookPath(Joi joi, String name) {
            return JoiExtensions.hookPath(owner, name, joi.getUuid());
        }

        @Override
        public JsonObject data(Joi joi) throws Exception {
            Joi stored = joiService.find(joi.getId());
            JsonElement data = stored == null ? null : stored.getAttributes().get(owner);
            return data != null && data.isJsonObject() ? data.getAsJsonObject().deepCopy() : new JsonObject();
        }

        @Override
        public void saveData(Joi joi, JsonObject data) throws Exception {
            joiService.update(joi, stored -> {
                if (data == null || data.isEmpty()) {
                    stored.getAttributes().remove(owner);
                } else {
                    stored.getAttributes().add(owner, data.deepCopy());
                }
            });
        }

        @Override
        public List<Joi> assistantsWithData() throws Exception {
            List<Joi> found = new ArrayList<>();
            for (Joi joi : joiService.findAll()) {
                if (!joi.isDeleted() && joi.getAttributes() != null && joi.getAttributes().has(owner)) {
                    found.add(joi);
                }
            }
            return found;
        }

        @Override
        public boolean tell(Joi joi, String kind, String text, JsonObject payload) throws Exception {
            if (kind == null || !EVENT_KIND.matcher(kind).matches()) {
                throw new IllegalArgumentException("The kind of an event is letters, digits and _: " + kind);
            }
            if (StringUtils.isBlank(text)) {
                throw new IllegalArgumentException("An event says something");
            }
            ExtensionEventTemplateData data = new ExtensionEventTemplateData();
            data.names(joiService.name(joi), personaService.userName());
            ExtensionSettings declared = extensions.settings(owner);
            data.setSource(declared != null && StringUtils.isNotBlank(declared.caption()) ? declared.caption() : owner);
            data.setReport(text.strip());
            String rendered = personaService.render(joi, AssistantPromptField.EXTENSION_EVENT, data).strip();
            // a node plays it as a plain turn about events (with a null cause it would be taken for a part the user switched)
            if (nodeService.tell(joi, rendered, NodeServiceImpl.EVENTS_WAITED, AssistantEvents.extension(owner, kind))) {
                return true;
            }
            QueuedEvent event = new QueuedEvent();
            event.setJoi(joi);
            event.setKind(AssistantEvents.extension(owner, kind));
            event.setOccurredAt(AppClock.now());
            event.setText(rendered);
            // told only in privacy mode, when it came in it
            event.setSecret(joiService.find(joi.getId()).isPrivacyMode());
            event.setPayload(payload == null ? null : payload.toString());
            queuedEventService.save(event);
            return false;
        }

        @Override
        public String setAlert(Joi joi, String when, String note, String function, JsonObject arguments) throws Exception {
            return alertService.add(joi, when, note, function, arguments, false).id();
        }
    }
}
