package com.github.enerccio.joi.protocol;

import com.github.enerccio.joi.protocol.http.*;
import com.github.enerccio.joi.protocol.node.*;
import com.github.enerccio.llm.commons.protocol.auth.AuthInfo;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.protocol.auth.DeviceAuthorization;
import com.github.enerccio.llm.commons.protocol.auth.LocalToken;
import com.github.enerccio.llm.commons.protocol.auth.OAuthEndpoints;
import com.github.enerccio.llm.commons.protocol.auth.OAuthError;
import com.github.enerccio.llm.commons.protocol.auth.OAuthMetadata;
import com.github.enerccio.llm.commons.protocol.auth.TokenResponse;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Messages of the API as the server writes them: the samples that {@link SchemaContractTest} checks against the schemas, and
 * that the Swift generator writes out as the fixtures of the Swift package's tests (a decode and an encode of each).
 */
public final class ProtocolSamples {

    private ProtocolSamples() {
    }

    /** The HTTP API's messages. */
    public static List<Record> http() {
        List<Record> out = new ArrayList<>();
        Usage usage = new Usage(812, 64, 900, 4100, 7300);
        Audio audio = new Audio("audio/mpeg", "SUQz");
        out.add(new ServerInfo("1.0", "joi-server", "0.1.0",
                new AuthInfo(List.of(AuthMethod.TOKEN, AuthMethod.OAUTH),
                        new OAuthEndpoints("http://h/oauth/device_authorization", "http://h/oauth/token", "http://h/?device="))));
        out.add(new ServerInfo("1.0", "joi-server", "0.1.0", new AuthInfo(List.of(AuthMethod.NONE), null)));
        out.add(new Me("peter", "Peter", AuthMethod.NONE, List.of()));
        out.add(new Me("peter", "Peter", AuthMethod.TOKEN, List.of("READ", "WRITE", "UPDATE", "EXTENSIONS")));
        out.add(new ExtensionList(List.of(new ExtensionInfo("joi-anthropic.jar", "com.github.enerccio.joi.anthropic", "Anthropic", "1.0.0",
                "ACTIVE", false, true, true, "ab12"), new ExtensionInfo("old.jar", "old", null, null, "INSTALLED", true, false, null, null))));
        out.add(new UpdateStatus(true, false, false, true, true, "1.0.0", "abc", "master", "origin/master", "def", false,
                "2026-11-27T10:00:00Z", null, null));
        out.add(new ChatHistory(List.of(new ChatEntry("m0", "2026-11-17T19:00:00Z", "user", "What is on the page?", null, "desk", "A recipe.",
                        null, List.of("img0"), true),
                new ChatEntry("m1", "2026-11-18T19:00:00Z", "event", null, "node.first_boot", "desk", "I'm awake."),
                new ChatEntry("m2", "2026-11-18T19:01:00Z", "user", "Hi", null, null, null),
                new ChatEntry("m4", "2026-11-18T19:02:00Z", "user", "Look", null, null, "Nice.", List.of("img1"))), true));
        out.add(new TaskList(List.of(new TaskInfo("t1", "Weather in Prague", "web_search", "Search the web", "waiting", "What is the weather in Prague?", null,
                null, null, "2026-11-20T10:00:00Z", null, null, null))));
        out.add(new TaskInfo("t2", "Read the page", "fetch_page", null, "done", "What does it say?", "https://example.com/", "It says hello.", null,
                "2026-11-20T10:00:00Z", "2026-11-20T10:01:00Z", "2026-11-20T10:02:00Z",
                List.of(new TaskStep("system", "Find it.", null), new TaskStep("assistant", null, "[{\"name\":\"read_page\"}]"),
                        new TaskStep("tool", "Hello", null))));
        out.add(new ChatLog("m3", "2026-11-20T10:00:00Z", "task.auto_approved", "Approved automatically: web_search"));
        out.add(new ChatHistory(List.of(new ChatEntry("m3", "2026-11-20T10:00:00Z", "log", "Approved", "task.approved", null, null)), false));
        out.add(new TaskDenial(null));
        out.add(new TaskDenial("Not now"));
        out.add(new AutoApprovalList(List.of(new AutoApproval("web_search", "web_search", "Search the web"), new AutoApproval("fetch_page", "fetch_page", null))));
        out.add(new AutoApprovalList(List.of()));
        out.add(new TaskApproval(null));
        out.add(new TaskApproval(true));
        out.add(new JoiList(List.of(new JoiSummary("2f0c", "Joi", "2026-11-18T19:00:00Z"), new JoiSummary("88aa", "Kairo", null))));
        out.add(new JoiInfo("2f0c", "Joi", "Peter", new Personality("warm", "Warm"), null, "Hey Joi", null, "Gemma", new Voice("Higgs", "C", "low and warm"),
                new JoiAnimations("p1", null, "p2", List.of("p3", "p4"), List.of())));
        out.add(new JoiInfo("2f0c", "Joi", "Peter", null, "cheerful", "Hey Joi", null, null, null, null));
        out.add(new JoiInfo("2f0c", "Joi", "Peter", null, null, "Hey Joi", null, "Gemma", null, null, true));
        out.add(new ImageUpload("i1", "image/jpeg", 183_000, 1568, 1176));
        out.add(new FileOffer("f3a9", "study.pdf", 2_400_000, "application/pdf", "/api/v1/jois/2f0c/offers/f3a9", "2026-12-11T09:00:00Z",
                "The paper you asked for"));
        out.add(new FileOffer("f3aa", "notes", 12, null, "/api/v1/jois/2f0c/offers/f3aa", "2026-12-11T09:00:00Z", null));
        Download joim = new Download("http://h/api/v1/models/m1/joim", "a".repeat(64), 120_000_000, "2026-11-19T12:00:00Z", true);
        out.add(new BodyInfo("b1", "Street", new BodyModel("m1", "Ryuu", joim), null,
                List.of(new BodyPart("group:eyes", "eyes", "bare", "bare", true, List.of(new BodyPartState("bare", "bare", true,
                        List.of(new BodyToggle("Band", null, false, false))))), new BodyPart("t1", "halo", null, null, false, null)),
                List.of(new BodyToggle("Band", null, false, true), new BodyToggle("Body", "Hide Halo", true, true)),
                "Silver hair.", new BodyAnimations(false, List.of(new BodyAnimation("a1", "Wave", null, true)),
                new Download("http://h/api/v1/bodies/b1/joia", "b".repeat(64), 5000, "2026-11-19T12:00:00Z", false))));
        out.add(new BodyInfo("b1", null, new BodyModel("m1", null, null), null, List.of(), null, null, new BodyAnimations(true, List.of(), null)));
        out.add(new BodyInfo("b1", "Street", null, null, List.of(), null, null, new BodyAnimations(true, List.of(), null),
                List.of(new BodyOutfit("o1", "Casual", "A pink hoodie.", true), new BodyOutfit("o2", "Sailor", null, false)),
                List.of(new BodyColor("Hair", 120, 0.5, 1, "#ff8800", 0), new BodyColor("Eyes", 0, 1, 1, null, -90))));
        out.add(new ChatRequest("Hi!", null, null, null, null));
        out.add(new ChatRequest("", null, null, null, null, List.of("img1", "img2")));
        out.add(new ChatRequest("Hi!", false, true, true, "kitchen"));
        out.add(new ChatReply("m1", "Hello.", null, "cheerful", "Gemma", audio, null, usage));
        out.add(new ChatReply("m1", "Hello.", "hm", null, null, null, "The speech server is down", usage));
        out.add(new TextDelta("Hel"));
        out.add(new AudioChunk(0, "Hello.", "audio/wav", "UklG"));
        out.add(new Done("m1", null));
        out.add(new ApiError("not_found", "No such assistant"));
        out.add(new DeviceAuthorization("dc", "WDJB-MJHT", "http://h/?device", "http://h/?device=WDJB-MJHT", 600, 5));
        out.add(new TokenResponse("joia_x", "Bearer", 3600, "joir_y"));
        out.add(new LocalToken("joil_x", "Bearer", 3600));
        out.add(new OAuthError("authorization_pending", null));
        out.add(new OAuthMetadata("http://h", "http://h/oauth/device_authorization", "http://h/oauth/token",
                List.of(AuthProtocol.DEVICE_CODE_GRANT, AuthProtocol.REFRESH_TOKEN_GRANT), List.of("none")));
        return out;
    }

    /** The node WebSocket's messages and frames. */
    public static List<Record> node() {
        List<Record> out = new ArrayList<>();
        JsonObject path = new JsonObject();
        path.addProperty("type", "string");
        JsonObject properties = new JsonObject();
        properties.add("path", path);
        JsonObject parameters = new JsonObject();
        parameters.addProperty("type", "object");
        parameters.add("properties", properties);
        JsonObject arguments = new JsonObject();
        arguments.addProperty("path", "~/notes.md");

        Hello hello = new Hello(JoiProtocol.NODE_VERSION, "6f1d-4c2a", "desk", "desktop", "joi-node 0.1.0", "2f0c",
                List.of(NodePart.TOOLS, NodePart.AUDIO_OUT, NodePart.APPROVALS), null, null);
        out.add(hello);
        out.add(new Hello("1.3", "n1", "kitchen-pi", null, null, "2f0c", List.of(), "joi_x", true));
        out.add(new Welcome("1.2", "joi-server", "0.1.0", "s1", new JoiSummary("2f0c", "Joi", null), 30));
        out.add(new Welcome("1.5", "joi-server", "0.1.0", "s1", new JoiSummary("2f0c", "Joi", null), 30, "2026-11-20T10:00:00Z"));
        out.add(new Hello("1.5", "n1", "desk", "desktop", null, "2f0c", List.of(), null, true,
                new Resume("2026-11-20T10:00:00Z", "2026-11-20T10:05:00Z", 1006)));
        out.add(new Resume(null, null, null));
        JsonObject capabilities = new JsonObject();
        capabilities.addProperty("microphone", true);
        Manifest manifest = new Manifest(3, "macos 26.1", "aarch64", capabilities,
                List.of(new ToolDefinition("read_file", "Reads a text file", parameters, ToolTier.ALLOW),
                        new ToolDefinition("shell", "Runs a command", parameters, ToolTier.ASK, null, true)));
        out.add(manifest);
        out.add(new Manifest(0, null, null, null, List.of()));
        out.add(new Say("What's on my calendar?", null, null));
        out.add(new Say("Hi", false, true));
        out.add(new Say("Hi", null, null, true));
        out.add(new Say("", null, null, null, List.of("img1")));
        out.add(new Stop(null));
        out.add(new Stop("t1"));
        out.add(new Display(true));
        out.add(new PartSwitch("group:eyes", "bare"));
        out.add(new OutfitSwitch("o2"));
        out.add(new PartKept("group:eyes", "bare", true));
        out.add(new PartRefused("group:eyes", "bare", "Not in front of the guests."));
        out.add(new PartRefused("group:eyes", "bare", null));
        out.add(new PlayAnimation("5b1e0c4e-0000-4000-8000-000000000001", "wave", null));
        out.add(new PlayAnimation("5b1e0c4e-0000-4000-8000-000000000001", "dance", true));
        out.add(new MoodState("happy", "Happy", "happy", 0.7, null));
        out.add(new MoodState("sleepy", "Sleepy", "relaxed", 0.3, "half"));
        out.add(new MoodState(null, null, null, null, null));
        out.add(new PrivacyState(true, "2026-11-30T10:15:00Z"));
        out.add(new PrivacyState(false, null));
        out.add(new StanceState("7f1c2e9a-0b1d-4c5e-9f00-3a2b1c0d4e5f", "Dance"));
        out.add(new StanceState(null, null));
        out.add(new ShowExpression("happy", 0.9, 3.0));
        out.add(new ShowExpression("blush", null, null));
        out.add(new ShowExpression(null, null, null));
        out.add(new ToolUse("desk__read_file", "{\"path\":\"~/notes.md\"}", "milk, eggs", true));
        out.add(new ToolUse("desk__shell", "{}", null, false));
        out.add(new ToolCall("c1", "read_file", arguments, "t1", 60));
        out.add(new ToolCall("c2", "shell", new JsonObject(), null, 60));
        out.add(new ToolProgress("c1", "Reading"));
        out.add(new ToolResult("c1", true, "milk, eggs", null));
        out.add(new ToolResult("c2", false, "The user said no", "denied"));
        out.add(new ToolResult("c3", true, "The picture /Users/me/cat.jpg (1200x800) is shown to you after the results.", null, List.of("img1")));
        out.add(new ToolCancel("c2", null));
        out.add(new Approval("c2", ApprovalState.ASKED, null, null));
        out.add(new Approval("c2", ApprovalState.ALLOWED, "session", "voice"));
        out.add(new ServerEvent("body", "2026-11-19T12:00:00Z"));
        out.add(new TurnStart("s1", "first_boot"));

        out.add(new Frame("hello", null, null, SchemaContractTest.GSON.toJsonTree(hello)));
        out.add(new Frame("say", "t1", null, SchemaContractTest.GSON.toJsonTree(new Say("Hi", null, null))));
        out.add(new Frame("text", null, "t1", SchemaContractTest.GSON.toJsonTree(new TextDelta("Hel"))));
        out.add(new Frame("ping", "p1", null, null));
        out.add(new Frame("pong", null, "p1", null));
        return out;
    }
}
