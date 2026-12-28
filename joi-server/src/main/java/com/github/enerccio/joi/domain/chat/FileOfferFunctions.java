package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.node.FileOffers;
import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.settings.AssistantAppSettings;
import com.github.enerccio.joi.protocol.node.FileOffer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.node.NodeSession;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService.Access;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileException;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.function.FunctionContinuation;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What hands a file of her workspace to the user on one of her nodes, among the core's functions for her files ({@link WorkspaceFunctions}).
 * {@code offer_file_to_clipboard} hands a text file to the clipboard: the text does not pass through her, the server reads the file and calls the
 * node's {@code offer_to_clipboard} tool with it, where the user decides. {@code offer_file} offers a file of any kind on a node that can save files
 * (its tool {@code offer_file}, protocol 1.22): the server makes an offer ({@link FileOffers}) and calls the node with its name, size and the
 * address the node downloads it from with its own credentials when the user takes it. Both are offered in every turn, with or without such a node.
 */
public class FileOfferFunctions implements WorkspaceFunctions {

    private static final Logger log = LoggerFactory.getLogger(FileOfferFunctions.class);

    public static final String OFFER = "offer_file_to_clipboard";
    /** The tool of a node that puts text on the user's clipboard, when the user agrees ({@code joi-node}: {@code ClipboardOffers}). */
    public static final String NODE_TOOL = "offer_to_clipboard";
    /** Her function that offers a file to the user's device, and the node tool it calls ({@link FileOffer#TOOL}). */
    public static final String OFFER_FILE = "offer_file";

    @Autowired
    private NodeService nodeService;
    @Autowired
    private JoiWorkspaceService workspaceService;
    @Autowired
    private FileOffers fileOffers;
    @Autowired
    private JoiAppSettingsService appSettingsService;

    private final ObjectMapper jackson = new ObjectMapper();

    @Override
    public List<FunctionDefinition> functions(Joi joi, Access access) {
        return List.of(offer(joi, access), offerFile(joi, access));
    }

    private FunctionDefinition offer(Joi joi, Access access) {
        ObjectNode schema = jackson.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("path").put("type", "string").put("description", "The path of the file in your workspace, for example /notes/command.sh.");
        properties.putObject("node").put("type", "string").put("description",
                "The name of the node whose clipboard it is for; the one you are talking through when left out.");
        schema.putArray("required").add("path");
        return FunctionDefinition.dynamic(OFFER, "Puts a text file of your workspace on the user's clipboard on their machine (on some machines they see the "
                + "text first and decide whether it is copied), so say what you are offering and why. Use it for what they are to paste "
                + "somewhere (a script, a command, a text). It does not show them the text in the chat. For a short text of your own, use "
                + "the clipboard tool of the node directly.", schema,
                (continuation, arguments) -> offer(joi, access, text(arguments, "path"), text(arguments, "node"), continuation));
    }

    private FunctionDefinition offerFile(Joi joi, Access access) {
        ObjectNode schema = jackson.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("path").put("type", "string").put("description", "The path of the file in your workspace, for example /downloads/study.pdf.");
        properties.putObject("note").put("type", "string").put("description", "What the file is, in a few words, shown with the offer.");
        properties.putObject("node").put("type", "string").put("description",
                "The name of the device to offer it on; the one you are talking through when left out.");
        schema.putArray("required").add("path");
        return FunctionDefinition.dynamic(OFFER_FILE, "Offers a file of your workspace (of any kind: a PDF, a table, an image, a text) to the user "
                + "on their device (a phone, a computer): they see its name and size and save it where they want, or dismiss it. Use it when "
                + "they ask for a file or want to keep one. The file does not pass through you and is not shown in the chat; say what you "
                + "offered.", schema, (continuation, arguments) -> offerFile(joi, access, text(arguments, "path"), text(arguments, "note"),
                text(arguments, "node"), continuation));
    }

    private void offerFile(Joi joi, Access access, String path, String note, String node, FunctionContinuation<Object> continuation) {
        if (path == null) {
            continuation.fail("Give the path of the file");
            return;
        }
        try {
            List<NodeSession> sessions = nodeService.sessionsWithTool(joi, FileOffer.TOOL);
            NodeSession session = node == null ? sessions.stream().findFirst().orElse(null)
                    : sessions.stream().filter(s -> node.equalsIgnoreCase(s.name())).findFirst().orElse(null);
            if (session == null) {
                continuation.fail(node == null ? "No device of the user that can save a file is connected now."
                        : "The device " + node + " cannot take a file: " + (sessions.isEmpty() ? "none can now"
                        : "these can: " + sessions.stream().map(NodeSession::name).collect(Collectors.joining(", "))));
                return;
            }
            VirtualFileSystem files = workspaceService.open(joi, access);
            var file = files.parse(path);
            var entry = files.stat(file);
            if (entry == null || entry.directory()) {
                continuation.fail((entry == null ? "There is no file " + file : file + " is a folder") + ". Look at your files with list_files");
                return;
            }
            int hours = appSettingsService.part(AssistantAppSettings.class, AssistantAppSettings.DEFAULT).fileOfferHoursOrDefault();
            FileOffers.Offer offer = fileOffers.offer(joi.getUuid(), file.toString(), access == Access.PRIVATE_TURN, hours, java.time.Instant.now());
            FileOffer arguments = new FileOffer(offer.id(), file.getName(), entry.size(), java.net.URLConnection.guessContentTypeFromName(file.getName()),
                    "/api/v1/jois/" + joi.getUuid() + "/offers/" + offer.id(), offer.expires().toString(), note);
            nodeService.callTool(session, FileOffer.TOOL, com.google.gson.JsonParser.parseString(new com.google.gson.Gson().toJson(arguments))
                    .getAsJsonObject(), continuation);
        } catch (VirtualFileException e) {
            continuation.fail(e.getMessage());
        } catch (Exception e) {
            log.warn("The offer of the file {} failed: {}", path, e.getMessage(), e);
            continuation.fail("It failed: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    private void offer(Joi joi, Access access, String path, String node, FunctionContinuation<Object> continuation) {
        if (path == null) {
            continuation.fail("Give the path of the file");
            return;
        }
        try {
            List<NodeSession> sessions = nodeService.sessionsWithTool(joi, NODE_TOOL);
            NodeSession session = node == null ? sessions.stream().findFirst().orElse(null)
                    : sessions.stream().filter(s -> node.equalsIgnoreCase(s.name())).findFirst().orElse(null);
            if (session == null) {
                continuation.fail(node == null ? "No node of yours can take a clipboard offer now: the user has not allowed it on any."
                        : "The node " + node + " cannot take a clipboard offer: " + (sessions.isEmpty() ? "none can now"
                        : "these can: " + sessions.stream().map(NodeSession::name).collect(Collectors.joining(", "))));
                return;
            }
            String text;
            try {
                VirtualFileSystem files = workspaceService.open(joi, access);
                text = files.readText(files.parse(path));
            } catch (VirtualFileException e) {
                continuation.fail(e.getMessage() + ". Look at your files with list_files");
                return;
            }
            JsonObject arguments = new JsonObject();
            arguments.addProperty("title", path.substring(path.lastIndexOf('/') + 1));
            arguments.addProperty("text", text);
            nodeService.callTool(session, NODE_TOOL, arguments, continuation);
        } catch (Exception e) {
            log.warn("The offer of {} to the clipboard failed: {}", path, e.getMessage(), e);
            continuation.fail("It failed: " + StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        return value instanceof String string && !string.isBlank() ? string.strip() : null;
    }
}
