package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.chat.WebResults;
import com.github.enerccio.joi.domain.service.WebResultService;
import com.github.enerccio.joi.domain.chat.JoiInference;
import com.github.enerccio.llm.commons.domain.service.InferenceSession;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualEntry;
import com.github.enerccio.llm.commons.domain.service.agent.ShownImages;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.github.enerccio.joi.domain.chat.TaskLoop;
import com.github.enerccio.joi.domain.chat.WebLookup;
import com.github.enerccio.joi.domain.chat.WebResearch;
import com.github.enerccio.joi.domain.chat.FileOfferFunctions;
import com.github.enerccio.joi.domain.chat.turn.TurnControllerEvent.Registration;
import com.github.enerccio.joi.domain.chat.turn.TurnEvents;
import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.joi.domain.collections.JoiTaskStatus;
import com.github.enerccio.joi.domain.collections.TaskMessageRole;
import com.github.enerccio.joi.domain.collections.TextLLMType;
import com.github.enerccio.joi.domain.events.AssistantEvents;
import com.github.enerccio.joi.domain.jobs.JoiJobs;
import com.github.enerccio.llm.commons.domain.service.job.JobCallType;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.model.impl.JoiTaskMessage;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.model.impl.ToolMetadata;
import com.github.enerccio.joi.domain.service.ToolMetadataService;
import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.domain.tools.AssistantPromptField;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.JoiTaskMessageService;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.service.JoiTaskService;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.web.TaskInfos;
import com.github.enerccio.joi.domain.service.PersonaService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.domain.service.ToolPermissionService;
import com.github.enerccio.joi.domain.service.WebTaskService;
import com.github.enerccio.joi.domain.service.WebToolSettingsService;
import com.github.enerccio.joi.domain.service.WebToolSettingsService.Pages;
import com.github.enerccio.joi.domain.service.WebToolSettingsService.Search;
import com.github.enerccio.joi.domain.templates.TaskEventTemplateData;
import com.github.enerccio.joi.domain.templates.WebTaskTemplateData;
import com.github.enerccio.joi.domain.components.PrivateModel;
import com.github.enerccio.joi.domain.tools.ApprovableTool;
import com.github.enerccio.joi.domain.tools.ServerTool;
import com.github.enerccio.joi.domain.extensions.JoiExtensions;
import com.github.enerccio.joi.domain.extensions.ExtensionTaskRunner;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.domain.web.SearchSource;
import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.domain.service.InferenceServices;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.github.enerccio.joi.domain.chat.ChatService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public class WebTaskServiceImpl implements WebTaskService, InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(WebTaskServiceImpl.class);

    @Autowired
    private com.github.enerccio.joi.domain.service.PrivacyService privacyService;

    @Autowired
    private JoiTaskService taskService;
    @Autowired
    private JoiTaskMessageService messageService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private ToolPermissionService permissionService;
    @Autowired
    private ToolMetadataService metadataService;
    @Autowired
    private WebToolSettingsService settingsService;
    @Autowired
    private ChatService chatService;
    @Autowired
    private NodeService nodeService;
    @Autowired
    private QueuedEventService queuedEventService;
    @Autowired
    private PersonaService personaService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private UserService userService;
    @Autowired
    private User currentUser;
    @Autowired
    private AIService aiService;
    @Autowired
    private JoiWorkspaceService workspaceService;

    @Autowired
    private WebResultService webResultService;
    @Autowired
    private InferenceServices inferenceServices;
    @Autowired
    private JoiExtensions extensions;
    @Autowired
    private ExtensionTaskRunner extensionTasks;
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "joi-task");
        thread.setDaemon(true);
        return thread;
    });
    /** The assistants a task runs for now: one at a time each. */
    private final Set<Long> running = ConcurrentHashMap.newKeySet();
    /** The tasks that run now, and those that are asked to stop. */
    private final Set<Long> active = ConcurrentHashMap.newKeySet();
    private final Set<Long> stopping = ConcurrentHashMap.newKeySet();
    /** Who watches the tasks of an assistant (the Tasks tab), by the id of the assistant. */
    private final java.util.Map<Long, List<Runnable>> watchers = new ConcurrentHashMap<>();
    /** The status of each task as its nodes were last told, so a step of its transcript is not a frame. */
    private final java.util.Map<Long, JoiTaskStatus> told = new ConcurrentHashMap<>();
    private Registration registration;

    @Override
    public void afterPropertiesSet() {
        // every turn that ends may have left a task that was waiting for it
        registration = chatService.addEventObserver(TurnEvents.AFTER_CLEANUP, observation -> {
            try {
                if (observation.getJoi() != null) {
                    drain(observation.getJoi());
                }
            } catch (Exception e) {
                log.warn("The tasks of the assistant were not looked at: {}", e.getMessage(), e);
            }
        });
    }

    @Override
    public void destroy() {
        if (registration != null) {
            registration.unregister();
        }
        executor.shutdownNow();
    }

    // ----------------------------------------------------------------------------------------------------------------
    // what she and the user do
    // ----------------------------------------------------------------------------------------------------------------

    @Override
    public JoiTask submit(Joi joi, ApprovableTool tool, String question, String url, String title, String arguments, String toolCallId)
            throws Exception {
        ToolPermission permission = permissionService.effective(joi, tool);
        if (permission == ToolPermission.DENY) {
            throw new NotAllowedException("The use of " + tool.function() + " is not allowed");
        }
        JoiTask task = new JoiTask();
        task.setJoi(joi);
        task.setRole(TextLLMType.DEEP_REASONING);
        task.setTool(tool.function());
        task.setTitle(StringUtils.abbreviate(StringUtils.normalizeSpace(StringUtils.firstNonBlank(title, question, url, tool.function())), 90));
        task.setInstructions(StringUtils.defaultIfBlank(question, null));
        task.setUrl(StringUtils.defaultIfBlank(url, null));
        task.setToolCallId(toolCallId);
        task.setArguments(StringUtils.defaultIfBlank(arguments, null));
        task.setToolDescription(StringUtils.defaultIfBlank(tool.description(), null));
        task.setStatus(permission == ToolPermission.ALLOW ? JoiTaskStatus.QUEUED : JoiTaskStatus.WAITING);
        boolean standing = permission == ToolPermission.ASK && autoApproves(joi, tool);
        task.setAutoApproved(standing);
        JoiTask saved = saveTask(task);
        if (standing) {
            // the answer the user would give, given by what they allowed ahead of time
            return approve(saved);
        }
        if (permission == ToolPermission.ALLOW) {
            drain(joi);
        }
        return saved;
    }

    @Override
    public ApprovableTool tool(String function) {
        ServerTool server = ServerTool.of(function);
        return server != null ? server : extensions.tool(function);
    }

    @Override
    public boolean autoApproves(Joi joi, ApprovableTool tool) throws Exception {
        ToolMetadata metadata = metadataService.find(ToolScope.JOI, joi, tool);
        return metadata != null && metadata.isAutoApprove();
    }

    @Override
    public void autoApprove(Joi joi, ApprovableTool tool, boolean on) throws Exception {
        requireOwn(joi);
        ToolMetadata metadata = metadataService.edit(ToolScope.JOI, joi, tool);
        if (!on && metadata.getId() == null) {
            return;
        }
        metadata.setAutoApprove(on ? tool.function() : null, tool.description());
        metadataService.save(metadata);
        note(joi, on ? "task.standing_approval" : "task.standing_approval_removed", on
                ? "The user approved " + tool.function() + " ahead of time: its tasks are approved without asking"
                : "The user takes back the approval of " + tool.function() + ": its tasks ask again");
        if (on) {
            for (JoiTask waiting : taskService.findByStatus(joi, List.of(JoiTaskStatus.WAITING))) {
                if (tool.function().equals(waiting.getTool())) {
                    waiting.setAutoApproved(true);
                    approve(saveTask(waiting));
                }
            }
        }
    }

    @Override
    public List<ApprovableTool> autoApproved(Joi joi) throws Exception {
        requireOwn(joi);
        List<ApprovableTool> tools = new ArrayList<>();
        List<ApprovableTool> all = new ArrayList<>(List.of(ServerTool.values()));
        extensions.declaredTools().forEach(declared -> all.add(declared.tool()));
        for (ApprovableTool tool : all) {
            if (autoApproves(joi, tool)) {
                tools.add(tool);
            }
        }
        return tools;
    }

    @Override
    public JoiTask approve(JoiTask task) throws Exception {
        JoiTask own = own(task);
        require(own, JoiTaskStatus.WAITING, "waits for an answer");
        own.setStatus(JoiTaskStatus.QUEUED);
        JoiTask saved = saveTask(own);
        note(joi(own), own.isAutoApproved() ? "task.auto_approved" : "task.approved", (own.isAutoApproved()
                ? "Approved automatically (the standing approval of " + own.getTool() + "): " : "Approved by the user: " + own.getTool() + " ")
                + quoted(own));
        drain(joi(own));
        return saved;
    }

    @Override
    public JoiTask approve(JoiTask task, boolean always) throws Exception {
        JoiTask approved = approve(task);
        if (always) {
            ApprovableTool tool = tool(approved.getTool());
            if (tool != null) {
                // this one was the user's own answer; the standing approval takes the others that wait and the later ones
                autoApprove(joi(approved), tool, true);
            }
        }
        return approved;
    }

    @Override
    public JoiTask deny(JoiTask task, String reason) throws Exception {
        JoiTask own = own(task);
        require(own, JoiTaskStatus.WAITING, "waits for an answer");
        own.setStatus(JoiTaskStatus.CANCELLED);
        own.setError(StringUtils.defaultIfBlank(StringUtils.strip(reason), null));
        own.setFinishedAt(AppClock.now());
        JoiTask saved = saveTask(own);
        note(joi(own), "task.denied", "Denied by the user: " + own.getTool() + " " + quoted(own)
                + (own.getError() == null ? "" : " (" + own.getError() + ")"));
        report(joi(own), saved, "not allowed by the user", null, StringUtils.defaultIfBlank(StringUtils.strip(reason), null), "denied");
        return saved;
    }

    @Override
    public JoiTask cancel(JoiTask task) throws Exception {
        JoiTask own = own(task);
        if (own.getStatus().isFinished()) {
            throw new IllegalStateException("The task is over already");
        }
        if (own.getStatus() == JoiTaskStatus.RUNNING) {
            // the loop stops between its steps and ends the task
            stopping.add(own.getId());
            return own;
        }
        own.setStatus(JoiTaskStatus.CANCELLED);
        own.setFinishedAt(AppClock.now());
        JoiTask saved = saveTask(own);
        note(joi(own), "task.cancelled", "Cancelled by the user: " + own.getTool() + " " + quoted(own));
        report(joi(own), saved, "cancelled", null, null, "cancelled");
        return saved;
    }

    @Override
    public List<JoiTask> tasks(Joi joi) throws Exception {
        requireOwn(joi);
        List<JoiTask> all = new ArrayList<>(taskService.findByStatus(joi, EnumSet.allOf(JoiTaskStatus.class)));
        Collections.reverse(all);
        return all;
    }

    @Override
    public Registration watch(Joi joi, Runnable onChange) throws Exception {
        requireOwn(joi);
        List<Runnable> list = watchers.computeIfAbsent(joi.getId(), id -> new java.util.concurrent.CopyOnWriteArrayList<>());
        list.add(onChange);
        return () -> list.remove(onChange);
    }

    private static String quoted(JoiTask task) {
        return "\"" + StringUtils.defaultString(task.getTitle()) + "\"";
    }

    /** Her nodes are sent the task when it is made and each time its status changes ({@code task} frame): one that waits is theirs to ask about. */
    private void tellNodes(JoiTask task) {
        try {
            JoiTaskStatus status = task.getStatus();
            JoiTaskStatus before = status.isFinished() ? told.remove(task.getId()) : told.put(task.getId(), status);
            if (before != status) {
                nodeService.task(task.getJoi(), TaskInfos.of(task, null));
            }
        } catch (RuntimeException e) {
            log.warn("The nodes were not told of the task {}: {}", task.getUuid(), e.getMessage());
        }
    }

    /** Writes what happened into her conversation, not for the model ({@link ChatService#log}); a note that fails is not a failure of the task. */
    private void note(Joi joi, String kind, String text) {
        try {
            chatService.log(joi, kind, text);
        } catch (Exception e) {
            log.warn("The note {} was not written: {}", kind, e.getMessage());
        }
    }

    private JoiTask saveTask(JoiTask task) throws Exception {
        JoiTask saved = taskService.save(task);
        changed(saved);
        return saved;
    }

    /** Tells the watchers of the task's assistant that one of its tasks changed. */
    private void changed(JoiTask task) {
        tellNodes(task);
        List<Runnable> list = watchers.get(task.getJoi().getId());
        if (list != null) {
            for (Runnable watcher : list) {
                try {
                    watcher.run();
                } catch (RuntimeException e) {
                    log.warn("A watcher of the tasks failed: {}", e.getMessage());
                }
            }
        }
    }

    @Override
    public JoiTask find(String uuid) throws Exception {
        JoiTask task = taskService.findForUser(uuid);
        return task == null || task.isDeleted() ? null : task;
    }

    private JoiTask own(JoiTask task) throws Exception {
        JoiTask stored = task == null || task.getId() == null ? null : taskService.find(task.getId());
        if (stored == null || stored.isDeleted()) {
            throw new IllegalArgumentException("No such task");
        }
        requireOwn(stored.getJoi());
        return stored;
    }

    private Joi joi(JoiTask task) throws Exception {
        return joiService.find(task.getJoi().getId());
    }

    private void requireOwn(Joi joi) throws Exception {
        Joi stored = joi == null || joi.getId() == null ? null : joiService.find(joi.getId());
        if (stored == null || stored.isDeleted() || stored.getOwner() == null || !stored.getOwner().getId().equals(currentUser.getId())) {
            throw new SecurityException("Not an assistant of the user");
        }
    }

    private static void require(JoiTask task, JoiTaskStatus status, String what) {
        if (task.getStatus() != status) {
            throw new IllegalStateException("The task is " + task.getStatus().name().toLowerCase() + ", not one that " + what);
        }
    }

    // ----------------------------------------------------------------------------------------------------------------
    // running
    // ----------------------------------------------------------------------------------------------------------------

    @Override
    public void drain(Joi joi) {
        Long joiId = joi.getId();
        User owner;
        try {
            // the user whose request this is: the turn's, or the one who approved
            owner = userService.find(currentUser.getId());
        } catch (Exception e) {
            log.warn("The tasks of the assistant were not looked at: {}", e.getMessage(), e);
            return;
        }
        // after the reply that is going on, and what waits behind it
        chatService.whenIdle(joi, () -> executor.submit(() -> inScope(owner, () -> next(joiId))));
    }

    private void inScope(User owner, Runnable work) {
        try (ApiRequestAttributes attributes = new ApiRequestAttributes(owner, new SessionPoint());
             InRequestScope _ = new InRequestScope(attributes)) {
            work.run();
        } catch (Throwable t) {
            log.error("A task could not run", t);
        }
    }

    /** Runs the oldest queued task of the assistant, then the next one, until none is left. */
    private void next(Long joiId) {
        if (!running.add(joiId)) {
            return;
        }
        try {
            Joi joi = joiService.find(joiId);
            if (joi == null || joi.isDeleted()) {
                return;
            }
            // a task that says it runs and is not one of ours is one the server was stopped in the middle of
            for (JoiTask stale : taskService.findByStatus(joi, List.of(JoiTaskStatus.RUNNING))) {
                if (!active.contains(stale.getId())) {
                    stale.setStatus(JoiTaskStatus.FAILED);
                    stale.setError("The server stopped while it ran");
                    stale.setFinishedAt(AppClock.now());
                    report(joi, saveTask(stale), "failed", null, stale.getError(), "failed");
                }
            }
            for (JoiTask task = first(joi); task != null; task = first(joi)) {
                JoiTask current = task;
                JoiJobs.run(JoiJobs.WEB_TASK, joiService.name(joi) + " · " + task.getTool(), JobCallType.LLM, () -> execute(joi, current));
            }
        } catch (Exception e) {
            log.warn("The tasks of the assistant failed: {}", e.getMessage(), e);
        } finally {
            running.remove(joiId);
        }
        // a task queued after the loop looked for the last time, while this one still ran, was left by its own drain
        try {
            Joi joi = joiService.find(joiId);
            if (joi != null && !joi.isDeleted() && first(joi) != null) {
                next(joiId);
            }
        } catch (Exception e) {
            log.warn("The tasks of the assistant were not looked at: {}", e.getMessage(), e);
        }
    }

    private JoiTask first(Joi joi) throws Exception {
        List<JoiTask> queued = taskService.findQueued(joi);
        return queued.isEmpty() ? null : queued.getFirst();
    }

    private void execute(Joi joi, JoiTask task) {
        Long id = task.getId();
        active.add(id);
        String status = "failed";
        String result = null;
        // what she is told: a research's answer kept as a web result she can read again (the task keeps the answer as it is)
        String told = null;
        String error = null;
        try {
            task.setStatus(JoiTaskStatus.RUNNING);
            task.setStartedAt(AppClock.now());
            task.setError(null);
            saveTask(task);

            // a private tool works only in privacy mode, on a private model: outside it what it reads would reach an external model (her
            // reply to the task's event is public)
            ApprovableTool approvable = tool(task.getTool());
            boolean secret = approvable != null && permissionService.isPrivate(joi, approvable);
            if (secret) {
                privateStill(joi, task);
            }
            if (ServerTool.of(task.getTool()) == ServerTool.WEB_DIRECT) {
                // her own search or page, approved: done as she asked, with no model, and what it gave is what she is told
                result = direct(joi, task);
            } else {
                // a task of a private talk (privacy mode on, or started from a private message) reads private words: a private model
                boolean privately = joiService.find(joi.getId()).isPrivacyMode() || privateOrigin(task);
                AI ai = privately ? privacyService.privateRole(joi, TextLLMType.DEEP_REASONING) : model(joi);
                if (ai == null) {
                    throw new IllegalStateException(privately
                            ? "Privacy mode is on and there is no private model to do it: choose a deep reasoning model in privacy mode, or mark one Private"
                            : "There is no model to do it: choose a deep reasoning or chat model");
                }
                if (secret && !PrivateModel.is(ai)) {
                    throw new IllegalStateException("The tool " + task.getTool() + " is private and the model of the task (" + ai.getName()
                            + ") is not marked private");
                }
                TaskLoop.Transcript transcript = transcript(task, ai);
                ServerTool tool = ServerTool.of(task.getTool());
                VirtualFileSystem files = workspaceService.open(joi, JoiWorkspaceService.Access.of(ai, joi.isPrivacyMode()));
                Map<String, String> before = snapshot(files);
                if (tool == null) {
                    // a task of an extension: its own functions, its own template
                    JoiExtensions.Task extensionTask = extensions.task(task.getTool());
                    if (extensionTask == null) {
                        throw new IllegalStateException("The extension of " + task.getTool() + " is not loaded");
                    }
                    try (InferenceSession _ = JoiInference.open(JoiInference.TASK, joi, ai)) {
                        result = extensionTasks.run(joi, task, extensionTask, inferenceServices.forAIOrThrow(ai), executor,
                                () -> stopping.contains(id), transcript);
                    }
                } else {
                    result = web(joi, task, tool, ai, transcript, id);
                }
                if (secret) {
                    // privacy mode may have been turned off while it ran: then nothing of it is kept or told
                    privateStill(joi, task);
                }
                result = withFiles(result, changed(before, snapshot(files)));
                if (tool != null) {
                    told = keptResearch(joi, task, result);
                }
            }
            if (secret) {
                privateStill(joi, task);
            }
            status = "finished";
        } catch (CancellationException e) {
            status = "cancelled";
        } catch (Exception e) {
            log.info("The task {} failed: {}", id, e.getMessage());
            if (e instanceof PrivacyOff) {
                // nothing of a private tool's work is kept or told outside privacy mode
                result = null;
                told = null;
            }
            error = StringUtils.abbreviate(StringUtils.defaultIfBlank(ExceptionUtils.getRootCauseMessage(e), e.toString()), 600);
        } finally {
            active.remove(id);
            stopping.remove(id);
        }
        try {
            JoiTask stored = taskService.find(id);
            stored.setStatus(switch (status) {
                case "finished" -> JoiTaskStatus.DONE;
                case "cancelled" -> JoiTaskStatus.CANCELLED;
                default -> JoiTaskStatus.FAILED;
            });
            stored.setResult(result);
            stored.setError(error);
            stored.setFinishedAt(AppClock.now());
            JoiTask ended = saveTask(stored);
            if ("cancelled".equals(status)) {
                note(joi, "task.cancelled", "Cancelled by the user: " + ended.getTool() + " " + quoted(ended));
            }
            report(joi, ended, status, told != null ? told : result, error, status.equals("finished") ? "done" : status);
        } catch (Exception e) {
            log.error("The end of the task {} was not kept", id, e);
        }
    }

    /** Her store of web results, fresh for the minutes of her search options. */
    private WebLookup.Kept kept(Joi joi, Search search) {
        return WebLookup.Kept.of(webResultService, joi, search.config().cacheMinutes());
    }

    /** A research's answer as a web result she can read again by its reference; null when it is empty or could not be kept. */
    private String keptResearch(Joi joi, JoiTask task, String result) {
        if (StringUtils.isBlank(result)) {
            return null;
        }
        try {
            return WebResults.block(webResultService.keep(joi, WebResultKind.TASK, null, task.getTitle(), result));
        } catch (Exception e) {
            log.warn("The result of the task {} was not kept as a web result: {}", task.getId(), e.getMessage(), e);
            return null;
        }
    }

    /** Her own search or page that waited for the user: the one search (the query in the instructions) or the page (the url). */
    private String direct(Joi joi, JoiTask task) throws Exception {
        Search search = settingsService.search(joi);
        WebLookup lookup = new WebLookup(search, settingsService.pages(joi), kept(joi, search));
        return task.getUrl() != null ? lookup.page(task.getUrl()) : lookup.search(task.getInstructions(), null);
    }

    /** The work of a web task: the search and the pages with the stronger model, and the files of her workspace. */
    private String web(Joi joi, JoiTask task, ServerTool tool, AI ai, TaskLoop.Transcript transcript, Long id) throws Exception {
        boolean withSearch = tool == ServerTool.WEB_SEARCH;
        Search search = settingsService.search(joi);
        Pages pages = settingsService.pages(joi);
        if (withSearch && search.config().usable().isEmpty()) {
            throw new IllegalStateException(search.config().sources().isEmpty() ? "No search source is set up (Administration or User Settings, Web tools)"
                    : "No search source may be used now (they are off, or only local ones are allowed)");
        }
        String instruction = personaService.render(joi, AssistantPromptField.WEB_TASK_PROMPT, instruction(joi, task, withSearch, search));
        WebResearch research = new WebResearch(inferenceServices.forAIOrThrow(ai), search, pages, withSearch, executor,
                () -> stopping.contains(id), transcript);
        // a task sees her private files only on a private model in privacy mode (privacy mode does not keep a task on a private model yet)
        JoiWorkspaceService.Access access = JoiWorkspaceService.Access.of(ai, joi.isPrivacyMode());
        research.withFiles(workspaceService.fileTools(joi, access));
        research.withDownloads(workspaceService.open(joi, access));
        research.withKept(kept(joi, search));
        if (ai.isMultimodal()) {
            // a model that does not see images is not offered view_image
            ShownImages shown = new ShownImages();
            research.withImages(workspaceService.imageTools(joi, access, shown), () -> workspaceService.shownImages(joi, access, shown));
        }
        try (InferenceSession _ = JoiInference.open(JoiInference.TASK, joi, ai)) {
            return research.run(ai, instruction);
        }
    }

    /** The transcript of a task: each step a message of the task, and the watchers told. */
    private TaskLoop.Transcript transcript(JoiTask task, AI ai) {
        Long id = task.getId();
        AtomicInteger ordinal = new AtomicInteger();
        return (role, content, reasoning, calls, toolCallId, usage) -> {
            try {
                JoiTaskMessage message = new JoiTaskMessage();
                message.setRole(role);
                message.setOrdinal(ordinal.incrementAndGet());
                message.setContent(content);
                message.setReasoning(reasoning);
                message.setToolCallId(toolCallId);
                message.setModelUsed(role == TaskMessageRole.ASSISTANT ? ai.getName() : null);
                if (calls != null) {
                    JsonArray array = new JsonArray();
                    calls.forEach(call -> {
                        JsonObject object = new JsonObject();
                        object.addProperty("id", call.getId());
                        object.addProperty("name", call.getName());
                        object.addProperty("arguments", call.getArguments());
                        array.add(object);
                    });
                    message.setToolCalls(array.toString());
                }
                if (usage != null) {
                    message.setPromptTokens(usage.promptTokens());
                    message.setTokenCount(usage.completionTokens());
                }
                messageService.append(task, message);
                changed(task);
            } catch (Exception e) {
                log.warn("The transcript of the task {} lost a step: {}", id, e.getMessage());
            }
        };
    }

    /** The files of the workspace with what tells a change: path to size and time. */
    private static Map<String, String> snapshot(VirtualFileSystem files) {
        Map<String, String> state = new java.util.TreeMap<>();
        for (VirtualEntry entry : files.walk(VirtualPath.ROOT, 1000)) {
            if (!entry.directory()) {
                state.put(entry.path().toString(), entry.size() + "/" + entry.modified());
            }
        }
        return state;
    }

    /** The paths that are new or different after the task. */
    private static List<String> changed(Map<String, String> before, Map<String, String> after) {
        return after.entrySet().stream().filter(file -> !file.getValue().equals(before.get(file.getKey()))).map(Map.Entry::getKey).toList();
    }

    /** What the task found, and the files it wrote or changed (she hands them to the user with {@code offer_file_to_clipboard}). */
    private String withFiles(String result, List<String> written) {
        if (written.isEmpty()) {
            return result;
        }
        StringBuilder out = new StringBuilder(result).append("\n\nFiles in your workspace, written or changed by this task (").append(FileOfferFunctions.OFFER)
                .append(" offers one to the user's clipboard):");
        for (String name : written) {
            out.append("\n- ").append(name);
        }
        return out.toString();
    }

    private WebTaskTemplateData instruction(Joi joi, JoiTask task, boolean withSearch, Search search) throws Exception {
        WebTaskTemplateData data = new WebTaskTemplateData();
        data.names(joiService.name(joi), personaService.userName());
        data.setToday(LocalDate.now().toString());
        data.setQuestion(task.getInstructions());
        data.setUrl(task.getUrl());
        if (withSearch) {
            data.setSources(search.config().usable().stream().map(WebTaskServiceImpl::describe).collect(Collectors.joining("\n")));
        }
        data.setMaxSearches(String.valueOf(search.config().maxSearches()));
        data.setMaxPages(String.valueOf(search.config().maxPages()));
        return data;
    }

    private static String describe(SearchSource source) {
        String sites = source.sites().isEmpty() ? "" : ", only " + String.join(", ", source.sites());
        return "- " + source.name() + " (" + source.type().name().toLowerCase() + sites + ")";
    }

    /** Refuses a task of a private tool when privacy mode is off now (read again: it may have changed while the task ran). */
    private void privateStill(Joi joi, JoiTask task) throws Exception {
        Joi now = joiService.find(joi.getId());
        if (now == null || !now.isPrivacyMode()) {
            throw new PrivacyOff("The tool " + task.getTool() + " is private and privacy mode is off: it works only in privacy mode");
        }
    }

    /** A task of a private tool outside privacy mode. */
    private static final class PrivacyOff extends IllegalStateException {
        PrivacyOff(String message) {
            super(message);
        }
    }

    /** Whether the task was started from a private message (its id is read without loading the lazy message). */
    private boolean privateOrigin(JoiTask task) throws Exception {
        if (task.getOriginMessage() == null) {
            return false;
        }
        var origin = chatMessageService.find(task.getOriginMessage().getId());
        return origin != null && origin.isPrivateMode();
    }

    /** The stronger model of the assistant: hers, else the user's, else the chat model. */
    private AI model(Joi joi) throws Exception {
        List<AI> ais = aiService.findAllForUser();
        for (Long id : new Long[]{joi.getReasoningModel(), personaService.getUserSetting().getReasoningModel()}) {
            AI ai = id == null ? null : ais.stream().filter(a -> id.equals(a.getId())).findFirst().orElse(null);
            if (ai != null) {
                return ai;
            }
        }
        return chatService.chatModel(joi);
    }

    // ----------------------------------------------------------------------------------------------------------------
    // telling her
    // ----------------------------------------------------------------------------------------------------------------

    /**
     * The message of the user she started the task for: the latest one the user wrote before the task was made (the turn
     * that made it is stored when it ends, so it is there when the task is). Null for a task the user made themselves.
     */
    private ChatMessage origin(Joi joi, JoiTask task) {
        try {
            if (task.getCreation() == null) {
                return null;
            }
            List<ChatMessage> latest = new ArrayList<>(chatMessageService.findLatest(joi, 12));
            Collections.reverse(latest);
            for (ChatMessage message : latest) {
                if (message.getType() == ChatMessageType.USER && StringUtils.isNotBlank(message.getInput())
                        && message.getSentAt() != null && !message.getSentAt().after(task.getCreation())) {
                    return message;
                }
            }
        } catch (Exception e) {
            log.debug("The message of task {} was not found: {}", task.getId(), e.getMessage());
        }
        return null;
    }

    /** She is told, in one event: through a node that is connected, else when one connects. */
    private void report(Joi joi, JoiTask task, String statusWords, String result, String reason, String status) {
        try {
            TaskEventTemplateData data = new TaskEventTemplateData();
            data.names(joiService.name(joi), personaService.userName());
            data.setTitle(task.getTitle());
            if (StringUtils.isNotBlank(task.getInstructions())
                    && !StringUtils.normalizeSpace(task.getInstructions()).equals(task.getTitle())) {
                data.setQuestion(task.getInstructions());
            }
            ChatMessage origin = origin(joi, task);
            data.setUserMessage(origin == null ? null : StringUtils.abbreviate(StringUtils.strip(origin.getInput()), 1500));
            data.setStatus(statusWords);
            data.setResult(result);
            // an error is what it says; a refusal carries the user's words
            if ("denied".equals(status)) {
                data.setReason(reason);
            } else {
                data.setError(reason);
            }
            String text = personaService.render(joi, AssistantPromptField.TASK_EVENT, data).strip();
            if (!nodeService.tell(joi, text, NodeServiceImpl.TASK_ENDED)) {
                JsonObject payload = new JsonObject();
                payload.addProperty("task", task.getUuid());
                payload.addProperty("status", status);
                QueuedEvent event = new QueuedEvent();
                event.setJoi(joi);
                event.setKind(AssistantEvents.TASK_ENDED);
                event.setOccurredAt(AppClock.now());
                event.setText(text);
                // told only in privacy mode, when it came in it
                event.setSecret(joiService.find(joi.getId()).isPrivacyMode());
                event.setPayload(payload.toString());
                queuedEventService.save(event);
            }
        } catch (Exception e) {
            log.warn("She was not told that the task {} ended: {}", task.getId(), e.getMessage(), e);
        }
    }
}
