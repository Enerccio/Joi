package com.github.enerccio.joi.domain.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.enerccio.joi.domain.bodies.ModelFiles;
import com.github.enerccio.joi.domain.bodies.UnityFixtures;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.extensions.JoiExtensionLoader;
import com.github.enerccio.joi.domain.extensions.JoiExtensions;
import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.Body;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.model.impl.ToolMetadata;
import com.github.enerccio.joi.domain.node.NodeSession;
import com.github.enerccio.joi.domain.node.NodeTransport;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.joi.domain.service.NodeService;
import com.github.enerccio.joi.domain.service.ToolMetadataService;
import com.github.enerccio.joi.domain.service.WebToolSettingsService;
import com.github.enerccio.joi.domain.service.impl.AlertServiceImpl;
import com.github.enerccio.joi.domain.service.impl.NodeServiceImpl;
import com.github.enerccio.joi.domain.tools.ServerTool;
import com.github.enerccio.joi.domain.tools.ToolPermission;
import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.domain.web.SearchSource;
import com.github.enerccio.joi.domain.web.SearchSourceType;
import com.github.enerccio.joi.domain.web.WebSearchConfig;
import com.github.enerccio.joi.extensions.ExtensionTask;
import com.github.enerccio.joi.extensions.ExtensionTool;
import com.github.enerccio.joi.extensions.JoiExtension;
import com.github.enerccio.joi.extensions.JoiExtensionContext;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * The functions the model is given in one turn with every source of them on: their order and their full definitions, as in
 * {@code tools-golden.json}. They stand before everything else in her prompt, so a function that moves or a word that changes makes the
 * model server read the whole prompt again. After a change that is meant, write the file again with {@code -Djoi.golden.write=true}
 * (the test fails then, so that it never passes by writing) and read its diff.
 */
class ToolsGoldenTest extends PlatformTestBase {

    private static final String GOLDEN = "tools-golden.json";
    private static final String WRITE = "joi.golden.write";
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();

    private static final String OWNER = "golden-ext";
    private static final ExtensionTool SHELF = new ExtensionTool("golden_shelf", "The shelf", "Lists the books", ToolPermission.ALLOW);
    private static final ExtensionTool READ = new ExtensionTool("golden_read", "Reading", "Reads a book and answers", ToolPermission.ASK);
    /** The functions of her alerts name the zone of the server: one zone, wherever the test runs. */
    private static final ZoneId ZONE = ZoneId.of("Europe/Prague");

    @Autowired
    private ChatService chatService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private NodeService nodeService;
    @Autowired
    private ApiKeyService apiKeyService;
    @Autowired
    private BodyService bodyService;
    @Autowired
    private ModelService modelService;
    @Autowired
    private AnimationPackService packService;
    @Autowired
    private ToolMetadataService metadataService;
    @Autowired
    private WebToolSettingsService webSettings;
    @Autowired
    private AlertServiceImpl alertService;
    @Autowired
    private JoiExtensions extensions;
    @Autowired
    private JoiExtensionLoader loader;

    private Joi joi;
    private NodeSession node;

    @BeforeEach
    void setUp() throws Exception {
        // the administrator's permissions another test may have left
        loginAdmin();
        for (ToolMetadata left : metadataService.findAll(ToolScope.APP, null)) {
            metadataService.delete(left, true);
        }
        login();
        // a model that sees images is offered view_image
        OpenAICompatible ai = createAI();
        ai.setMultimodal(true);
        ai = (OpenAICompatible) aiService.save(ai);
        joi = joiService.create("Mira");
        joi.setChatModel(ai.getId());
        joi = joiService.save(joi);
        ((NodeServiceImpl) nodeService).setGreeting(false);
        body();
        web();
        extension();
        node();
    }

    @AfterEach
    void tearDown() {
        if (node != null) {
            nodeService.closed(node);
        }
        ((NodeServiceImpl) nodeService).setGreeting(true);
        extensions.unregisterAll(OWNER);
        alertService.setClock(AppClock.INSTANCE);
    }

    /** Two bodies, the active one with an expression, a part to switch and an outfit, and two animations. */
    private void body() throws Exception {
        File source = UnityFixtures.glb(Files.createTempDirectory("vrm").resolve("m.vrm").toFile(), """
                {"nodes": [{"name": "Headgear", "mesh": 0}],
                 "meshes": [{"extras": {"targetNames": ["Hide Halo"]}, "weights": [0], "primitives": [{}]}],
                 "extensions": {"VRMC_vrm": {"humanoid": {"humanBones": {"hips": {}}},
                   "expressions": {"preset": {"happy": {"morphTargetBinds": [{}]}, "sad": {"morphTargetBinds": [{}]}}}}}}
                """);
        File file = ModelFiles.uploadFile(modelService.uploadFolder(), "Golden.vrm");
        Files.copy(source.toPath(), file.toPath());
        Model model = modelService.find(modelService.attach(new Model(), file, "Golden.vrm").getId());
        model.getCapabilityNames().put("key:Headgear/Hide Halo", "golden halo");
        model.getPartShown().put("key:Headgear/Hide Halo", "A golden halo floats above you.");
        model.getPartHidden().put("key:Headgear/Hide Halo", "Nothing floats above you now.");
        model = modelService.save(model);
        Body street = bodyService.create(joi, "Street");
        street.setModel(model);
        street = bodyService.save(street);
        bodyService.addOutfit(street, "Casual", "A pink hoodie.", null);
        bodyService.create(joi, "Spare");
        for (String name : List.of("Wave", "Dance")) {
            AnimationPack pack = new AnimationPack();
            pack.setName(name);
            pack.setDescription("You " + name.toLowerCase() + ".");
            packService.save(pack);
        }
    }

    /** Somewhere to search (nothing is asked of it) and every tool of the web allowed. */
    private void web() throws Exception {
        SearchSource source = new SearchSource("home", "home", SearchSourceType.SEARXNG, true, false, "https://search.example", null, List.of(), null);
        webSettings.saveSearch(ToolScope.USER, null, new WebSearchConfig(List.of(source), null, 5, 5, null, false, null, false, 3, 3), Map.of());
        for (ServerTool tool : List.of(ServerTool.WEB_DIRECT, ServerTool.WEB_SEARCH, ServerTool.FETCH_PAGE)) {
            ToolMetadata metadata = metadataService.edit(ToolScope.USER, null, tool);
            metadata.setPermission(ToolPermission.ALLOW);
            metadataService.save(metadata);
        }
    }

    /** An extension with a function of its own and one that runs as a task. */
    private void extension() {
        JoiExtension extension = (JoiExtension) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {JoiExtension.class},
                (_, method, args) -> {
                    if (method.getName().equals("onJoiLoad")) {
                        JoiExtensionContext context = (JoiExtensionContext) args[1];
                        context.declareTool(SHELF);
                        context.offerTools(_ -> List.of(FunctionDefinition.dynamic(SHELF.function(), "Lists the books of a shelf",
                                schema("shelf"), (continuation, _) -> continuation.complete("Dune"))));
                        context.offerTask(new ReadTask());
                    }
                    return null;
                });
        Bundle bundle = (Bundle) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Bundle.class},
                (_, method, _) -> method.getName().equals("getSymbolicName") ? OWNER : null);
        loader.load(extension, bundle, LoggerFactory.getLogger("extension." + OWNER));
    }

    private static ObjectNode schema(String property) {
        ObjectNode schema = new ObjectMapper().createObjectNode().put("type", "object");
        schema.putObject("properties").putObject(property).put("type", "string");
        schema.putArray("required").add(property);
        return schema;
    }

    private static class ReadTask implements ExtensionTask {
        @Override
        public ExtensionTool tool() {
            return READ;
        }

        @Override
        public String description() {
            return "Reads a book of the user and answers a question about it.";
        }

        @Override
        public ObjectNode parameters() {
            return schema("question");
        }

        @Override
        public Work prepare(Joi joi, Map<String, Object> arguments) {
            throw new UnsupportedOperationException("never called here");
        }
    }

    /** A node that is connected and offers two tools. */
    private void node() throws Exception {
        String token = apiKeyService.create("node", Set.of(ApiScope.READ, ApiScope.WRITE), null).token();
        node = nodeService.open(new NodeTransport() {
            @Override
            public void send(String text) {
                // what she plays and is told on the node is not looked at
            }

            @Override
            public void close(int code, String reason) {
                // a refusal shows as the node's tools missing
            }
        }, "Bearer " + token);
        nodeService.receive(node, "{\"type\": \"hello\", \"id\": \"h1\", \"data\": {\"protocol\": \"1.5\", \"nodeId\": \"golden\", \"name\": \"desk\","
                + " \"kind\": \"desktop\", \"software\": \"test\", \"joi\": \"" + joi.getUuid() + "\", \"parts\": [\"tools\"]}}");
        nodeService.receive(node, """
                {"type": "manifest", "data": {"version": 1, "os": "macos", "tools": [
                  {"name": "note", "description": "Notes a thing down", "tier": "allow",
                   "parameters": {"type": "object", "properties": {"text": {"type": "string"}}}},
                  {"name": "beep", "description": "Beeps", "tier": "ask", "parameters": {"type": "object", "properties": {}}}]}}
                """);
    }

    /** The functions the model got in a turn at that time. */
    private JsonArray tools(String text, String now) throws Exception {
        alertService.setClock(Clock.fixed(Instant.parse(now), ZONE));
        llm.enqueue(MockLLMResponse.text("Hi."));
        int before = llm.getCompletionRequests().size();
        chatService.chat(joi, new TurnInput(text, null, false, false), null).get(30, TimeUnit.SECONDS);
        assertThat(llm.getCompletionRequests()).hasSize(before + 1);
        return llm.getCompletionRequests().getLast().getBody().getAsJsonArray("tools");
    }

    private static List<String> names(JsonArray tools) {
        return tools.asList().stream().map(JsonElement::getAsJsonObject)
                .map(tool -> tool.getAsJsonObject("function").get("name").getAsString()).toList();
    }

    @Test
    void herFunctionsAreTheRecordedOnesInTheRecordedOrder() throws Exception {
        JsonArray tools = tools("Hello", "2026-12-02T20:00:00Z");
        JsonArray again = tools("Hello again", "2026-12-03T09:17:00Z");
        // the same in the next turn, to the byte
        assertThat(names(again)).containsExactlyElementsOf(names(tools));
        assertThat(PRETTY.toJson(again)).isEqualTo(PRETTY.toJson(tools));

        String actual = PRETTY.toJson(tools) + "\n";
        if (Boolean.getBoolean(WRITE)) {
            // Surefire gives the module's folder; an IDE runs in it
            Path file = Path.of(System.getProperty("basedir", "."), "src", "test", "resources")
                    .resolve(getClass().getPackageName().replace('.', '/')).resolve(GOLDEN);
            Files.createDirectories(file.getParent());
            Files.writeString(file, actual);
            fail("Written: " + file + ". Read its diff and run the test again without -D" + WRITE);
        }
        String golden;
        try (InputStream in = getClass().getResourceAsStream(GOLDEN)) {
            assertThat(in).as(GOLDEN + " (written with -D" + WRITE + "=true)").isNotNull();
            golden = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        assertThat(names(tools)).as("the order of her functions").containsExactlyElementsOf(names(JsonParser.parseString(golden).getAsJsonArray()));
        assertThat(actual).as("the definitions of her functions").isEqualTo(golden);
    }
}
