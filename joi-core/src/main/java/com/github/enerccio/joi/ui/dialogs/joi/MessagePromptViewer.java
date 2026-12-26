package com.github.enerccio.joi.ui.dialogs.joi;

import com.github.enerccio.joi.domain.chat.ToolUsage;
import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.MessagePrompt;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.service.MessagePromptService;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.github.enerccio.llm.commons.ui.dialogs.PromptDescriptor;
import com.github.enerccio.llm.commons.ui.dialogs.PromptViewerDialog;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vaadin.flow.component.button.Button;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * What was sent to the model for her messages, read only, in the platform's {@link PromptViewerDialog}: the prompt of one message
 * (<i>Prompt info</i>, the button of a message in the Chats tab) or her latest messages, newest first (<i>Prompt history</i>, the
 * button above the transcript). The sections are the request (the {@link MessagePrompt} she was given, the messages under their
 * roles), her reasoning, her response, the tools she called and the details (model, tokens, times, what was recalled). Unlike the
 * prompt-history extension's list, which keeps the requests of a session in memory, this reads what is stored with the messages,
 * so it is there after a restart and for the turns that came from a node.
 */
@Configurable
public class MessagePromptViewer {

    /** How many of her latest messages the history lists. */
    public static final int HISTORY = 50;

    /** How much of the input the list shows. */
    private static final int INPUT_COLUMN = 80;

    @Autowired
    private Localization loc;

    @Autowired
    private MessagePromptService messagePromptService;

    @Autowired
    private ChatMessageService chatMessageService;

    private final DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM);

    /** Opens the prompt of the message. */
    public PromptViewerDialog<ChatMessage> openInfo(ChatMessage message) {
        PromptViewerDialog<ChatMessage> dialog = new PromptViewerDialog<>(sections(PromptDescriptor.titled(
                loc.getValue(J_L.LABEL_PROMPT_INFO) + " · " + sentAt(message))), () -> List.of(message));
        return open(dialog);
    }

    /** Opens the prompts of her latest messages, newest first. */
    public PromptViewerDialog<ChatMessage> openHistory(Joi joi) {
        PromptDescriptor<ChatMessage> descriptor = PromptDescriptor.<ChatMessage>titled(loc.getValue(J_L.LABEL_PROMPT_HISTORY))
                .column(loc.getValue(J_L.LABEL_SENT_AT), this::sentAt)
                .growColumn(loc.getValue(J_L.LABEL_PROMPT_INPUT), this::inputColumn)
                .column(loc.getValue(L.LABEL_MODEL), m -> StringUtils.defaultString(m.getModelUsed()))
                .column(loc.getValue(J_L.LABEL_PROMPT_TOKENS), this::tokensColumn)
                .emptyText(loc.getValue(J_L.MSG_NO_PROMPTS_YET));
        PromptViewerDialog<ChatMessage> dialog = new PromptViewerDialog<>(sections(descriptor), () -> history(joi));
        return open(dialog);
    }

    /** Her latest messages that went to a model, newest first. */
    List<ChatMessage> history(Joi joi) {
        try {
            List<ChatMessage> latest = new ArrayList<>(chatMessageService.findLatest(joi, HISTORY));
            latest.removeIf(m -> m.getType() == ChatMessageType.LOG);
            Collections.reverse(latest);
            return latest;
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
            return List.of();
        }
    }

    private PromptViewerDialog<ChatMessage> open(PromptViewerDialog<ChatMessage> dialog) {
        Button close = new Button(loc.getValue(L.LABEL_CLOSE), e -> dialog.close());
        dialog.getFooter().add(close);
        dialog.open();
        return dialog;
    }

    private PromptDescriptor<ChatMessage> sections(PromptDescriptor<ChatMessage> descriptor) {
        return descriptor
                // the stored prompt is read and inflated once per message shown, never for the list
                .stableSection(loc.getValue(J_L.LABEL_PROMPT_REQUEST), this::request)
                .section(loc.getValue(J_L.LABEL_REASONING), m -> StringUtils.defaultString(m.getResponseReasoning()))
                .section(loc.getValue(J_L.LABEL_PROMPT_RESPONSE), this::response)
                .section(loc.getValue(J_L.LABEL_TOOL_CALLS), this::tools)
                .section(loc.getValue(J_L.LABEL_PROMPT_DETAILS), this::details)
                .emptyText(loc.getValue(J_L.MSG_NO_PROMPTS_YET));
    }

    private String sentAt(ChatMessage message) {
        return message.getSentAt() == null ? "" : format.format(message.getSentAt());
    }

    private String inputColumn(ChatMessage message) {
        String text = StringUtils.normalizeSpace(StringUtils.defaultString(message.getInput()));
        if (message.getType() == ChatMessageType.EVENT) {
            String kind = loc.getValue(J_L.LABEL_EVENT) + (StringUtils.isBlank(message.getEventKind()) ? "" : " · " + message.getEventKind());
            text = text.isEmpty() ? kind : kind + ": " + text;
        }
        return StringUtils.abbreviate(text, INPUT_COLUMN);
    }

    private String tokensColumn(ChatMessage message) {
        if (message.getPromptTokens() == null && message.getTokenCount() == null) {
            return "";
        }
        return (message.getPromptTokens() == null ? "?" : message.getPromptTokens()) + " → "
                + (message.getTokenCount() == null ? "?" : message.getTokenCount());
    }

    String request(ChatMessage message) {
        try {
            MessagePrompt prompt = messagePromptService.findByMessage(message);
            if (prompt == null || StringUtils.isBlank(prompt.getBuiltPrompt())) {
                return loc.getValue(J_L.MSG_NO_PROMPT_STORED);
            }
            return formatPrompt(prompt.getBuiltPrompt());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
            return "";
        }
    }

    String response(ChatMessage message) {
        String response = StringUtils.defaultString(message.getResponse());
        if (StringUtils.isNotBlank(message.getOriginalResponse())) {
            response += "\n\n── " + loc.getValue(J_L.LABEL_ORIGINAL_RESPONSE) + " ──\n" + message.getOriginalResponse();
        }
        return response;
    }

    String tools(ChatMessage message) {
        StringBuilder text = new StringBuilder();
        for (ToolUsage tool : ToolUsage.fromJson(message.getToolCalls())) {
            if (!text.isEmpty()) {
                text.append("\n\n");
            }
            text.append(tool.name());
            if (tool.failed()) {
                text.append(" (").append(loc.getValue(J_L.LABEL_TOOL_FAILED)).append(')');
            }
            text.append('\n').append(StringUtils.defaultIfBlank(tool.arguments(), "{}"));
            if (StringUtils.isNotBlank(tool.result())) {
                text.append("\n→ ").append(tool.result());
            }
        }
        return text.toString();
    }

    String details(ChatMessage message) {
        List<String> lines = new ArrayList<>();
        line(lines, J_L.LABEL_SENT_AT, sentAt(message));
        line(lines, L.LABEL_MODEL, message.getModelUsed());
        line(lines, J_L.LABEL_PROTOCOL_USED, message.getProtocolUsed());
        if (Boolean.TRUE.equals(message.getExternalModel())) {
            line(lines, J_L.LABEL_EXTERNAL_MODEL, loc.getValue(L.LABEL_YES));
        }
        line(lines, J_L.LABEL_PROMPT_NODE, message.getNode());
        line(lines, J_L.LABEL_MOOD, message.getMood());
        line(lines, J_L.LABEL_PROMPT_TOKENS_SENT, message.getPromptTokens());
        line(lines, J_L.LABEL_PROMPT_TOKENS_ANSWERED, message.getTokenCount());
        line(lines, J_L.LABEL_PROMPT_TOKENS_REASONING, message.getTokenReasoningCount());
        line(lines, J_L.LABEL_TIME_TO_FIRST_TOKEN, millis(message.getRequest(), message.getTtft()));
        line(lines, J_L.LABEL_REASONING_TIME, millis(message.getRequest(), message.getReasoningEnd()));
        line(lines, J_L.LABEL_GENERATION_TIME, millis(message.getRequest(), message.getResponseEnd()));
        try {
            MessagePrompt prompt = messagePromptService.findByMessage(message);
            if (prompt != null) {
                line(lines, J_L.LABEL_MEMORIES_IN_PROMPT, count(prompt.getRecalledMemories()));
                line(lines, J_L.LABEL_SUMMARIES_IN_PROMPT, count(prompt.getSummaries()));
            }
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
        return String.join("\n", lines);
    }

    private void line(List<String> lines, LocalizationKey label, Object value) {
        if (value != null && StringUtils.isNotBlank(value.toString())) {
            lines.add(loc.getValue(label) + ": " + value);
        }
    }

    private static String millis(Date from, Date to) {
        if (from == null || to == null) {
            return null;
        }
        return String.format(Locale.ROOT, "%.2f s", (to.getTime() - from.getTime()) / 1000.0);
    }

    /** How many uuids a stored JSON array names, null when none. */
    private static Integer count(String json) {
        if (StringUtils.isBlank(json)) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            return parsed.isJsonArray() ? parsed.getAsJsonArray().size() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The stored prompt (the messages of the request as a JSON array, {@code StoreStep.promptText}) as text: each message under its
     * role, with the tools it called and what it had attached. A prompt that is not such an array is shown as it is.
     */
    static String formatPrompt(String json) {
        JsonArray messages;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonArray()) {
                return json;
            }
            messages = parsed.getAsJsonArray();
        } catch (RuntimeException e) {
            return json;
        }
        StringBuilder text = new StringBuilder();
        for (JsonElement element : messages) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject message = element.getAsJsonObject();
            if (!text.isEmpty()) {
                text.append("\n\n");
            }
            text.append("── ").append(string(message, "role").toUpperCase(Locale.ROOT));
            String callId = string(message, "tool_call_id");
            if (!callId.isEmpty()) {
                text.append(" (").append(callId).append(')');
            }
            text.append(" ──\n").append(string(message, "content"));
            if (message.has("tool_calls") && message.get("tool_calls").isJsonArray()) {
                for (JsonElement call : message.getAsJsonArray("tool_calls")) {
                    JsonObject c = call.getAsJsonObject();
                    text.append("\n→ ").append(string(c, "name")).append(' ').append(string(c, "arguments"));
                    String id = string(c, "id");
                    if (!id.isEmpty()) {
                        text.append(" (").append(id).append(')');
                    }
                }
            }
            if (message.has("attachments") && message.get("attachments").isJsonArray()) {
                for (JsonElement attachment : message.getAsJsonArray("attachments")) {
                    JsonObject a = attachment.getAsJsonObject();
                    text.append("\n[").append(string(a, "name")).append(", ").append(string(a, "mimeType")).append(", ")
                            .append(string(a, "size")).append(" B]");
                }
            }
        }
        return text.toString();
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }
}
