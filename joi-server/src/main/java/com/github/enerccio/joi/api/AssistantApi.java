package com.github.enerccio.joi.api;

import com.github.enerccio.joi.api.JoiApi.ApiException;
import com.github.enerccio.joi.domain.collections.JoiTaskStatus;
import com.github.enerccio.joi.domain.extensions.JoiExtensionLoader;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.JoiTask;
import com.github.enerccio.joi.domain.model.impl.JoiTaskMessage;
import com.github.enerccio.joi.domain.node.FileOffers;
import com.github.enerccio.joi.domain.service.JoiTaskMessageService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService.Access;
import com.github.enerccio.joi.domain.service.WebTaskService;
import com.github.enerccio.joi.domain.tools.ApprovableTool;
import com.github.enerccio.joi.domain.web.TaskInfos;
import com.github.enerccio.joi.extensions.ExtensionHook;
import com.github.enerccio.joi.protocol.http.AutoApproval;
import com.github.enerccio.joi.protocol.http.AutoApprovalList;
import com.github.enerccio.joi.protocol.http.TaskApproval;
import com.github.enerccio.joi.protocol.http.TaskDenial;
import com.github.enerccio.joi.protocol.http.TaskInfo;
import com.github.enerccio.joi.protocol.http.TaskList;
import com.github.enerccio.joi.protocol.http.TaskStep;
import com.google.gson.Gson;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The calls of Joi's API that are the assistant's: her tasks and the answers to them, the tools approved ahead of time, the files she
 * offered, and, without credentials, the hooks of the extensions ({@code /api/v1/hooks}).
 */
public class AssistantApi implements JoiApiRoute, JoiApiOpenRoute {

    @Autowired
    private JoiApi api;

    @Autowired
    private WebTaskService webTaskService;

    @Autowired
    private JoiTaskMessageService joiTaskMessageService;

    @Autowired
    private FileOffers fileOffers;

    @Autowired
    private JoiWorkspaceService workspaceService;

    @Autowired
    private JoiExtensionLoader extensionLoader;

    private final Gson gson = new Gson();

    @Override
    public List<Endpoint> endpoints() {
        return List.of(
                new Endpoint("GET", "jois/*/auto-approved", (_, path, _, sink) -> api.json(sink, 200, autoApproved(api.joi(path.get(1))))),
                new Endpoint("PUT", "jois/*/auto-approved/*", (_, path, _, sink) -> api.json(sink, 200, autoApprove(api.joi(path.get(1)), path.get(3), true))),
                new Endpoint("DELETE", "jois/*/auto-approved/*", (_, path, _, sink) -> api.json(sink, 200, autoApprove(api.joi(path.get(1)), path.get(3), false))),
                new Endpoint("GET", "jois/*/tasks", (call, path, _, sink) -> api.json(sink, 200, tasks(call, api.joi(path.get(1))))),
                new Endpoint("GET", "jois/*/tasks/*", (_, path, _, sink) -> api.json(sink, 200, taskInfo(task(api.joi(path.get(1)), path.get(3)), true))),
                new Endpoint("POST", "jois/*/tasks/*/*",
                        (call, path, _, sink) -> api.json(sink, 200, taskCall(call, task(api.joi(path.get(1)), path.get(3)), path.get(4)))),
                new Endpoint("GET", "jois/*/offers/*", (_, path, _, sink) -> offeredFile(api.joi(path.get(1)), path.get(3), sink)));
    }

    // ----------------------------------------------------------------------------------------------------------------
    // tasks
    // ----------------------------------------------------------------------------------------------------------------

    private TaskList tasks(ApiCall call, Joi joi) throws Exception {
        String asked = call.query().get("status");
        JoiTaskStatus status = null;
        if (StringUtils.isNotBlank(asked)) {
            try {
                status = JoiTaskStatus.valueOf(asked.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("status is not one of queued, running, waiting, done, failed, cancelled: " + asked);
            }
        }
        List<TaskInfo> list = new ArrayList<>();
        for (JoiTask task : webTaskService.tasks(joi)) {
            if (status == null || task.getStatus() == status) {
                list.add(taskInfo(task, false));
            }
        }
        return new TaskList(list);
    }

    private AutoApprovalList autoApproved(Joi joi) throws Exception {
        List<AutoApproval> tools = new ArrayList<>();
        for (ApprovableTool tool : webTaskService.autoApproved(joi)) {
            tools.add(new AutoApproval(tool.function(), tool.function(), tool.description()));
        }
        return new AutoApprovalList(tools);
    }

    private AutoApprovalList autoApprove(Joi joi, String function, boolean on) throws Exception {
        ApprovableTool tool = webTaskService.tool(function);
        if (tool == null) {
            throw new ApiException(404, "not_found", "No tool " + function);
        }
        if (on != webTaskService.autoApproves(joi, tool)) {
            webTaskService.autoApprove(joi, tool, on);
        }
        return autoApproved(joi);
    }

    /** The task of the assistant; a task of another assistant or user is not found. */
    private JoiTask task(Joi joi, String uuid) throws Exception {
        JoiTask task = webTaskService.find(uuid);
        if (task == null || !task.getJoi().getId().equals(joi.getId())) {
            throw new ApiException(404, "not_found", "No task " + uuid);
        }
        return task;
    }

    private TaskInfo taskCall(ApiCall call, JoiTask task, String action) throws Exception {
        JoiTask done = switch (action) {
            case "approve" -> {
                TaskApproval approval = call.body().length == 0 ? null : gson.fromJson(call.text(), TaskApproval.class);
                yield webTaskService.approve(task, approval != null && Boolean.TRUE.equals(approval.always()));
            }
            case "deny" -> {
                TaskDenial denial = call.body().length == 0 ? null : gson.fromJson(call.text(), TaskDenial.class);
                yield webTaskService.deny(task, denial == null ? null : StringUtils.trimToNull(denial.reason()));
            }
            case "cancel" -> webTaskService.cancel(task);
            default -> throw new ApiException(404, "not_found", "Not found: " + call.method() + " " + call.path());
        };
        return taskInfo(done, false);
    }

    private TaskInfo taskInfo(JoiTask task, boolean steps) throws Exception {
        List<TaskStep> transcript = null;
        if (steps) {
            transcript = new ArrayList<>();
            for (JoiTaskMessage message : joiTaskMessageService.findByTask(task)) {
                transcript.add(new TaskStep(message.getRole().name().toLowerCase(Locale.ROOT),
                        StringUtils.defaultIfEmpty(message.getContent(), null), StringUtils.defaultIfEmpty(message.getToolCalls(), null)));
            }
        }
        return TaskInfos.of(task, transcript);
    }

    // ----------------------------------------------------------------------------------------------------------------
    // the files she offered
    // ----------------------------------------------------------------------------------------------------------------

    /**
     * A file she offered ({@code offer_file}): read from her workspace as she saw it when she offered it (her private files only when it
     * was offered in a private turn), copied to a temporary file and streamed from it.
     */
    private void offeredFile(Joi joi, String id, ApiSink sink) throws Exception {
        FileOffers.Offer offer = fileOffers.find(joi.getUuid(), id, Instant.now());
        if (offer == null) {
            throw new ApiException(404, "not_found", "No such offer, or it expired: ask her to offer the file again");
        }
        var files = workspaceService.open(joi, offer.privateTurn() ? Access.ALL : Access.PUBLIC);
        var file = files.parse(offer.path());
        var entry = files.stat(file);
        if (entry == null || entry.directory()) {
            throw new ApiException(404, "not_found", "The file " + offer.path() + " is gone from her workspace");
        }
        Path temp = Files.createTempFile("joi-offer-", ".tmp");
        try {
            try (InputStream in = files.open(file)) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            String name = file.getName();
            String ascii = name.replaceAll("[^\\x20-\\x7e]|\"", "_");
            String type = StringUtils.defaultIfBlank(java.net.URLConnection.guessContentTypeFromName(name), "application/octet-stream");
            sink.file(200, type, temp.toFile(), Map.of("Cache-Control", "private, no-store", "Content-Disposition",
                    "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + java.net.URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20")));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    // ----------------------------------------------------------------------------------------------------------------
    // the hooks of the extensions (webhooks): no credentials, the hook checks the call itself
    // ----------------------------------------------------------------------------------------------------------------

    @Override
    public String root() {
        return "hooks";
    }

    /** {@code /api/v1/hooks/<extension>/<name>/<her uuid>}: handed to the extension's hook, 404 for no hook or no assistant. */
    @Override
    public void handle(ApiCall call, String path, ApiSink sink) throws Exception {
        String[] segments = path.split("/");
        ExtensionHook.Answer answer = segments.length != 3 ? null
                : extensionLoader.callHook(segments[0], segments[1], segments[2], new ExtensionHook.Call(call.method(), call.headers(), call.query(), call.body()));
        if (answer == null) {
            JoiApi.error(sink, 404, "not_found", "Not found: " + call.path());
            return;
        }
        sink.respond(answer.status(), "text/plain;charset=UTF-8", answer.text().getBytes(StandardCharsets.UTF_8), Map.of());
    }
}
