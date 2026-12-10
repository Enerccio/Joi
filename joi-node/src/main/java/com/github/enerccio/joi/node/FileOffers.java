package com.github.enerccio.joi.node;

import com.github.enerccio.joi.protocol.node.FileOffer;
import com.github.enerccio.joi.protocol.node.ToolCall;
import com.github.enerccio.joi.protocol.node.ToolDefinition;
import com.github.enerccio.joi.protocol.node.ToolResult;
import com.github.enerccio.joi.protocol.node.ToolTier;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;

/**
 * The node's tool {@code offer_file} (protocol 1.22): the server calls it when she offers a file of her workspace (her function
 * {@code offer_file}), with a {@link FileOffer}. The node shows the offer and answers at once; nothing is downloaded until the user
 * takes it and chooses where it goes ({@link ServerClient#offeredFile}). On by default: an offer only shows a name and a size, and the
 * user decides; {@code off} ({@link NodeSettings.Node#files}) offers her no tool. A change of the choice sends a new manifest.
 */
public final class FileOffers implements NodeTool {

    /** The tool's name in the manifest. */
    public static final String TOOL = FileOffer.TOOL;

    private static final Gson GSON = new Gson();

    /** Shows the user an offer (on any thread; it must not wait for the user). */
    public interface Shower {
        void show(FileOffer offer) throws IOException;
    }

    private final NodeSettings settings;
    private final Shower shower;
    private volatile NodeTools host;

    public FileOffers(NodeSettings settings, Shower shower) {
        this.settings = settings;
        this.shower = shower;
    }

    @Override
    public String name() {
        return TOOL;
    }

    @Override
    public void bind(NodeTools host) {
        this.host = host;
    }

    /** Whether she may offer files here: the user's choice, on unless turned off. */
    public boolean on() {
        try {
            return !"off".equalsIgnoreCase(settings.node().files);
        } catch (IOException e) {
            return false;
        }
    }

    /** The user's choice: kept, and a new manifest sent. */
    public void setOn(boolean on) throws IOException {
        if (on == on()) {
            return;
        }
        settings.node().files = on ? null : "off";
        settings.saveNode();
        NodeTools to = host;
        if (to != null) {
            to.changed();
        }
    }

    @Override
    public ToolDefinition offered() {
        return on() ? definition() : null;
    }

    /**
     * The tool as it is offered. The server calls it for her function {@code offer_file}; she does not call it herself, so its description
     * says so (it is in her prompt like every node tool).
     */
    public ToolDefinition definition() {
        JsonObject parameters = new JsonObject();
        parameters.addProperty("type", "object");
        return new ToolDefinition(TOOL, "Shows the user a file of your workspace they can save on this device. Do not call it: use your function "
                + "offer_file, which calls it.", parameters, ToolTier.ALLOW);
    }

    @Override
    public ToolResult run(ToolCall call) {
        if (!TOOL.equals(call.tool())) {
            return new ToolResult(call.callId(), false, "This node has no tool " + call.tool(), "unknown_tool");
        }
        if (!on()) {
            return new ToolResult(call.callId(), false, "The user does not take files on this device.", "denied");
        }
        FileOffer offer;
        try {
            offer = GSON.fromJson(call.arguments(), FileOffer.class);
        } catch (RuntimeException e) {
            offer = null;
        }
        if (offer == null || offer.offer() == null || offer.path() == null || offer.name() == null || !offer.path().startsWith("/api/")) {
            return new ToolResult(call.callId(), false, "Not an offer of a file: use the function offer_file.", "bad_arguments");
        }
        try {
            shower.show(offer);
        } catch (IOException | RuntimeException e) {
            return new ToolResult(call.callId(), false, "The offer could not be shown: " + e.getMessage(), "failed");
        }
        return new ToolResult(call.callId(), true, "Shown to the user (" + safeName(offer.name()) + ", " + size(offer.size())
                + "): they save it where they want, or dismiss it.", null);
    }

    /** The name to save under: no folders, no control characters, never empty. */
    public static String safeName(String name) {
        String clean = name == null ? "" : name.replaceAll("[\\p{Cntrl}/\\\\:]", "_").strip();
        while (clean.startsWith(".")) {
            clean = clean.substring(1);
        }
        return clean.isEmpty() ? "file" : clean.length() > 200 ? clean.substring(clean.length() - 200) : clean;
    }

    /** A size for people: 512 B, 1.2 MB. */
    public static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(java.util.Locale.ROOT, value < 10 ? "%.1f %s" : "%.0f %s", value, units[unit]);
    }
}
