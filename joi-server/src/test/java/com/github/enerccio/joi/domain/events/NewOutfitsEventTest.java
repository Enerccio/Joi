package com.github.enerccio.joi.domain.events;

import com.github.enerccio.joi.domain.bodies.ModelFiles;
import com.github.enerccio.joi.domain.bodies.UnityFixtures;
import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.github.enerccio.joi.domain.events.CharacterEvent;
import com.github.enerccio.joi.domain.events.JoiEvents;
import com.github.enerccio.joi.domain.model.impl.Body;
import com.github.enerccio.joi.domain.model.impl.ChatMessage;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.ChatMessageService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** What is new to her while no node is connected waits as one event ({@code QueuedEventSink}); the outfits: {@code BodyOutfitsTest} of joi-core. */
class NewOutfitsEventTest extends PlatformTestBase {

    @Autowired
    private BodyService bodyService;
    @Autowired
    private ModelService modelService;
    @Autowired
    private JoiService joiService;
    @Autowired
    private ChatMessageService chatMessageService;
    @Autowired
    private QueuedEventService queuedEventService;

    private UI ui;
    private Joi joi;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
        joi = joiService.create("Mira");
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        ui = null;
    }

    /** A model of three pieces, each a mesh toggle; the hoodie is the only one on by default. */
    private Model wardrobe() throws Exception {
        Path dir = Files.createTempDirectory("vrm");
        File source = UnityFixtures.glb(dir.resolve("m.vrm").toFile(), """
                {"nodes": [{"name": "Hoodie", "mesh": 0}, {"name": "Skirt", "mesh": 1}, {"name": "Hat", "mesh": 2}],
                 "meshes": [{"primitives": [{}]}, {"primitives": [{}]}, {"primitives": [{}]}],
                 "extensions": {"VRMC_vrm": {"humanoid": {"humanBones": {"hips": {}}},
                   "expressions": {"preset": {"happy": {"morphTargetBinds": [{}]}}}}}}
                """);
        File file = ModelFiles.uploadFile(modelService.uploadFolder(), "Cherie.vrm");
        Files.copy(source.toPath(), file.toPath());
        Model model = modelService.find(modelService.attach(new Model(), file, "Cherie.vrm").getId());
        model.setName("Cherie");
        model.setAppearance("Pink hair, green eyes.");
        model.setDefaultStateMap(Map.of("mesh:Skirt", false, "mesh:Hat", false));
        return modelService.save(model);
    }

    private Body bodyOf(Model model, String name) throws Exception {
        Body body = bodyService.create(joi, name);
        body.setModel(model);
        return bodyService.save(body);
    }

    private void chatted() throws Exception {
        ChatMessage message = new ChatMessage();
        message.setJoi(joi);
        message.setType(ChatMessageType.USER);
        message.setSentAt(new Date());
        message.setInput("hi");
        chatMessageService.save(message);
    }

    private static Map<String, Boolean> shown(boolean hoodie, boolean skirt, boolean hat) {
        Map<String, Boolean> shown = new LinkedHashMap<>();
        shown.put("mesh:Hoodie", hoodie);
        shown.put("mesh:Skirt", skirt);
        shown.put("mesh:Hat", hat);
        return shown;
    }

    @Test
    void aNewBodyAndNewOutfitsAreToldOnceInOneEventThatGrows() throws Exception {
        Model model = wardrobe();
        Body street = bodyOf(model, "Street");
        // before she has chatted nothing is queued, but it counts as told
        bodyService.addOutfit(street, "Early", null, null);
        assertThat(bodyService.announce(street)).isEmpty();
        chatted();

        // a second body, not the one she is in: told with its description, and its outfit
        Body cherie = bodyOf(model, "Cherie");
        cherie.setDescription("A tall girl with pink hair.");
        bodyService.save(cherie);
        bodyService.addOutfit(cherie, "Casual", "A pink hoodie.", null);
        bodyService.addOutfit(cherie, "Sailor", null, shown(false, true, true));
        List<CharacterEvent> events = bodyService.announce(cherie);
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getKind()).isEqualTo(JoiEvents.BODY_ADDED);
        assertThat(events.getFirst().getText()).isEqualTo("A new body is yours now: Cherie. A tall girl with pink hair. "
                + "New outfits for your body Cherie: \"Casual\" (A pink hoodie.); \"Sailor\".");
        // nothing new, nothing queued
        assertThat(bodyService.announce(bodyService.find(cherie.getId()))).isEmpty();

        // a later outfit joins the waiting event instead of making another
        Body again = bodyService.find(cherie.getId());
        bodyService.addOutfit(again, "Swim", "A striped bikini.", null);
        events = bodyService.announce(again);
        assertThat(events).hasSize(1);
        List<QueuedEvent> waiting = queuedEventService.findWaiting(joi);
        assertThat(waiting).hasSize(1);
        assertThat(waiting.getFirst().getText()).endsWith("\nA new outfit for your body Cherie: \"Swim\" (A striped bikini.).")
                .startsWith("A new body is yours now: Cherie.");
        assertThat(waiting.getFirst().getPayload()).contains(cherie.getUuid());

        // the body she is in is told with her switch, not as new; its outfits are
        Body active = bodyService.active(joi);
        bodyService.addOutfit(active, "Evening", "A black dress.", null);
        events = bodyService.announce(active);
        assertThat(events).hasSize(1);
        assertThat(queuedEventService.findWaiting(joi).getFirst().getText()).endsWith("A new outfit for your body Street: \"Evening\" (A black dress.). You can put it on with set_outfit.");
    }
}
