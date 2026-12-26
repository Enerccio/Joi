package com.github.enerccio.joi;

import com.github.enerccio.joi.defaults.DefaultsProvider;
import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.bodies.ModelFiles;
import com.github.enerccio.joi.domain.bodies.UnityFixtures;
import com.github.enerccio.joi.domain.chat.ChatService;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.Body;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.persona.JoiPromptField;
import com.github.enerccio.joi.domain.persona.PromptField;
import com.github.enerccio.joi.domain.persona.PromptFields;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.joi.ui.tabs.CoreTab;
import com.github.enerccio.joi.ui.tabs.TabPlace;
import com.github.enerccio.joi.ui.workspace.JoiWorkspace;
import com.github.enerccio.joi.ui.workspace.parts.AdminPart;
import com.github.enerccio.joi.ui.workspace.parts.UserSettingsPart;
import com.github.enerccio.llm.commons.domain.service.InferenceSession;
import com.github.enerccio.llm.commons.domain.service.impl.job.JobRecorder;
import com.github.enerccio.llm.commons.domain.service.job.Jobs;
import com.github.enerccio.llm.commons.extensions.ExtensionService;
import com.github.enerccio.llm.commons.instruct.ExtensionServiceHolder;
import com.github.enerccio.llm.commons.loc.Language;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import com.github.enerccio.llm.commons.ui.widgets.HTabSheet;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.tabs.TabSheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.aspectj.AnnotationBeanConfigurerAspect;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An application on the core alone ({@code DESIGN.md}, Core and assistant): the context of {@code core-application-config.xml} has the core's
 * beans, what every application must bring (the database, the localization, the configuration, its defaults) and nothing of the assistant.
 * A character with a body answers in it, with the core's functions, and the core's dialogs and pages open.
 */
@SpringJUnitWebConfig(locations = "classpath:META-INF/spring/core-application-config.xml", inheritLocations = false)
@DirtiesContext
@ExtendWith(CoreApplicationTest.JvmWideState.class)
class CoreApplicationTest extends PlatformTestBase {

    /** What the application has instead of Joi's texts. */
    static class RoleplayDefaults extends JoiDefaults implements DefaultsProvider {

        @Override
        public JoiDefaults forLanguage(Language language) {
            return this;
        }

        @Override
        public String assistantName() {
            return "Narrator";
        }

        @Override
        public String masterTemplate() {
            return "You are {{char}}, a character in a story with {{user}}.{{#body}}\nBODY: {{.}}{{/body}}";
        }
    }

    /**
     * What a Spring context keeps for the whole JVM: the context of the other test classes stays alive in it, so what was its is put back
     * when this one is closed.
     */
    static class JvmWideState implements BeforeAllCallback {

        /** Before the context is made; put back when everything of the class is done, its context closed too. */
        @Override
        public void beforeAll(ExtensionContext context) {
            JvmWide state = JvmWide.now();
            context.getStore(ExtensionContext.Namespace.create(CoreApplicationTest.class)).put("before", (AutoCloseable) state::putBack);
        }
    }

    private record JvmWide(BeanFactory aspect, Supplier<Jobs.Owner> owners, ExtensionService extensions) {

        static JvmWide now() {
            Object support = ReflectionTestUtils.getField(AnnotationBeanConfigurerAspect.aspectOf(), "beanConfigurerSupport");
            return new JvmWide((BeanFactory) ReflectionTestUtils.getField(support, "beanFactory"), owner(), ExtensionServiceHolder.getInstance());
        }

        @SuppressWarnings("unchecked")
        private static Supplier<Jobs.Owner> owner() {
            return (Supplier<Jobs.Owner>) ReflectionTestUtils.getField(Jobs.class, "ownerResolver");
        }

        void putBack() {
            if (aspect != null) {
                AnnotationBeanConfigurerAspect.aspectOf().setBeanFactory(aspect);
                Jobs.setOwnerResolver(owners);
                ExtensionServiceHolder.bind(extensions);
                if (!InferenceSession.listeners().contains(JobRecorder.INSTANCE)) {
                    InferenceSession.addListener(JobRecorder.INSTANCE);
                }
            }
        }
    }

    @Autowired
    private ConfigurableApplicationContext context;
    @Autowired
    private ChatService chatService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private BodyService bodyService;
    @Autowired
    private ModelService modelService;
    @Autowired
    private AnimationPackService packService;
    @Autowired
    private PromptFields promptFields;

    private UI ui;

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        ui = null;
    }

    /** Where the class was loaded from: joi-core's JAR (or its classes, in the reactor), or joi-server's classes. */
    private static URL module(Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    @Test
    void theContextHasNoBeanOfTheAssistant() throws Exception {
        String root = "com.github.enerccio.joi.";
        List<String> joi = Arrays.stream(context.getBeanDefinitionNames()).map(name -> context.getBeanFactory().getBeanDefinition(name).getBeanClassName())
                .filter(name -> name != null && name.startsWith(root) && !name.contains("$")).toList();
        assertThat(joi).hasSizeGreaterThan(40);
        assertThat(joi).allSatisfy(name -> assertThat(module(Class.forName(name))).as(name).isEqualTo(module(Joi.class)));
        assertThat(module(JoiDatabase.class)).as("the assistant's classes are in another module than the core's").isNotEqualTo(module(Joi.class));
        assertThat(promptFields.all()).containsExactly((PromptField[]) JoiPromptField.values());
    }

    /** Two bodies, the active one with an expression, a part to switch and an outfit, and an animation. */
    private void body(Joi joi) throws Exception {
        File source = UnityFixtures.glb(Files.createTempDirectory("vrm").resolve("m.vrm").toFile(), """
                {"nodes": [{"name": "Headgear", "mesh": 0}],
                 "meshes": [{"extras": {"targetNames": ["Hide Halo"]}, "weights": [0], "primitives": [{}]}],
                 "extensions": {"VRMC_vrm": {"humanoid": {"humanBones": {"hips": {}}},
                   "expressions": {"preset": {"happy": {"morphTargetBinds": [{}]}}}}}}
                """);
        File file = ModelFiles.uploadFile(modelService.uploadFolder(), "Core.vrm");
        Files.copy(source.toPath(), file.toPath());
        Model model = modelService.find(modelService.attach(new Model(), file, "Core.vrm").getId());
        model.getCapabilityNames().put("key:Headgear/Hide Halo", "golden halo");
        model.getPartShown().put("key:Headgear/Hide Halo", "A golden halo floats above you.");
        model.getPartHidden().put("key:Headgear/Hide Halo", "Nothing floats above you now.");
        model = modelService.save(model);
        Body street = bodyService.create(joi, "Street");
        street.setModel(model);
        street = bodyService.save(street);
        bodyService.addOutfit(street, "Casual", "A pink hoodie.", null);
        bodyService.create(joi, "Spare");
        AnimationPack pack = new AnimationPack();
        pack.setName("Wave");
        pack.setDescription("You wave.");
        packService.save(pack);
    }

    @Test
    void aCharacterWithABodyAnswersWithTheCoresFunctions() throws Exception {
        login();
        Joi mira = joiService.create("Mira");
        mira.setChatModel(createAI().getId());
        mira = joiService.save(mira);
        body(mira);
        llm.enqueue(MockLLMResponse.text("Watch.").andToolCall("play_animation", "{\"animation\":\"Wave\"}").andToolCall("list_outfits", "{}"),
                MockLLMResponse.text("Good evening, traveller."));

        ChatService.Result result = chatService.chat(mira, new TurnInput("Hello", null, false, false), null).get(30, TimeUnit.SECONDS);
        assertThat(result.message().getResponse()).contains("Good evening, traveller.");

        var request = llm.getCompletionRequests().getFirst();
        assertThat(request.getBody().getAsJsonArray("tools").asList()).extracting(tool -> tool.getAsJsonObject().getAsJsonObject("function").get("name").getAsString())
                .containsExactly("change_body_part", "list_outfits", "set_outfit", "list_bodies", "switch_body",
                        "play_animation", "set_stance", "end_stance", "set_mood", "set_expression", "remember", "recall", "set_privacy_mode");
        // the application's own master template, with the core's body in it
        assertThat(request.getRawBody()).contains("You are Mira, a character in a story with").contains("BODY: You are in your body").doesNotContain("personal AI assistant");
        // nothing shows her: she is told so
        assertThat(llm.getCompletionRequests().get(1).getRawBody()).contains("not shown anywhere");
    }

    private static List<String> tabs(Component component) {
        TabSheet sheet = component instanceof TabSheet itself ? itself
                : (TabSheet) component.getChildren().filter(TabSheet.class::isInstance).findFirst().orElseThrow();
        return IntStream.range(0, sheet.getTabCount()).mapToObj(i -> sheet.getTabAt(i).getLabel()).toList();
    }

    private static long core(TabPlace place) {
        return Arrays.stream(CoreTab.values()).filter(tab -> tab.place() == place).count();
    }

    @Test
    void herDialogAndThePagesHaveTheCoresTabs() throws Exception {
        loginAdmin();
        ui = new UI();
        UI.setCurrent(ui);
        JoiDialog dialog = new JoiDialog(joiService.create("Mira"));
        dialog.create();
        HTabSheet tabs = dialog.getTabs();
        assertThat(IntStream.range(0, tabs.getTabCount()).mapToObj(i -> tabs.getTabAt(i).getLabel())).containsExactly("About", "Bodies", "Animations", "Templates", "Memories", "Summaries", "Chats");
        assertThat(tabs(new AdminPart().create())).hasSize((int) core(TabPlace.ADMIN)).doesNotContain("Tools");
        assertThat(tabs(new UserSettingsPart().create())).hasSize((int) core(TabPlace.USER_SETTINGS)).doesNotContain("Tools");
        assertThat(new JoiWorkspace().create()).isNotNull();
    }
}
