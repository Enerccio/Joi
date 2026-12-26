package com.github.enerccio.joi.ui.dialogs;

import com.github.enerccio.joi.domain.bodies.ModelFiles;
import com.github.enerccio.joi.domain.bodies.UnityFixtures;
import com.github.enerccio.joi.domain.collections.ChatMessageType;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.ComponentUtil;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Bodies: the dialog stores a new body once it has a name or a model and offers only models with a VRM; her first body
 * is the one she is in; switching and deleting tell her once she has chatted; her prompt describes the body she is in.
 */
class BodyDialogTest extends PlatformTestBase {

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

    private Model vrm(String name) throws Exception {
        Path dir = Files.createTempDirectory("vrm");
        File source = UnityFixtures.glb(dir.resolve("m.vrm").toFile(), """
                {"nodes": [{"name": "Headgear", "mesh": 0}],
                 "meshes": [{"extras": {"targetNames": ["Hide Halo"]}, "weights": [0], "primitives": [{}]}],
                 "extensions": {"VRMC_vrm": {"humanoid": {"humanBones": {"hips": {}}},
                   "expressions": {"preset": {"happy": {"morphTargetBinds": [{}]}, "blink": {"morphTargetBinds": [{}]}}}}}}
                """);
        File file = ModelFiles.uploadFile(modelService.uploadFolder(), name + ".vrm");
        Files.copy(source.toPath(), file.toPath());
        return modelService.attach(new Model(), file, name + ".vrm");
    }

    private void chatted() throws Exception {
        ChatMessage message = new ChatMessage();
        message.setJoi(joi);
        message.setType(ChatMessageType.USER);
        message.setSentAt(new Date());
        message.setInput("hi");
        chatMessageService.save(message);
    }

    @Test
    void aNewBodyIsStoredOnceItHasANameAndOffersOnlyModelsWithAVrm() throws Exception {
        Model ryuu = vrm("Ryuu");
        ryuu = modelService.find(ryuu.getId());
        ryuu.setAppearance("Silver hair, a black jacket.");
        ryuu = modelService.save(ryuu);
        Model fbx = new Model();
        fbx.setName("Unconverted");
        modelService.save(fbx);

        BodyDialog dialog = new BodyDialog(joi, null);
        dialog.create();
        assertThat(dialog.getModelSelect().getListDataView().getItems().toList()).containsExactly(ryuu.getId());
        dialog.getNameField().setValue(" ");
        assertThat(bodyService.findForJoi(joi)).isEmpty();

        dialog.getNameField().setValue("Street");
        dialog.getModelSelect().setValue(ryuu.getId());
        // how she looks is the model's, shown read only
        assertThat(dialog.getDescription().getValue()).isEqualTo("Silver hair, a black jacket.");
        Body body = bodyService.find(dialog.getBody().getId());
        assertThat(body.getName()).isEqualTo("Street");
        assertThat(body.getModel().getId()).isEqualTo(ryuu.getId());
        assertThat(body.getLookingGlassModel()).isNull();
        assertThat(body.isActive()).isTrue();
        assertThat(bodyService.findByModel(modelService.find(ryuu.getId()))).extracting(Body::getId).containsExactly(body.getId());
    }

    @Test
    void twoBodiesOfHersHaveNoSameNameAndARenameToATakenOneKeepsTheOldName() throws Exception {
        Body street = bodyService.create(joi, "Street");
        Body armor = bodyService.create(joi, "Armor");
        assertThatThrownBy(() -> bodyService.create(joi, " street ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(bodyService.nameTaken(joi, "STREET", null)).isTrue();
        assertThat(bodyService.nameTaken(joi, "Street", street)).isFalse();
        assertThat(bodyService.nameTaken(joi, " ", null)).isFalse();

        // a new body with a taken name is not stored
        BodyDialog fresh = new BodyDialog(joi, null);
        fresh.create();
        fresh.getNameField().setValue("Armor");
        assertThat(fresh.getNameField().isInvalid()).isTrue();
        assertThat(bodyService.findForJoi(joi)).hasSize(2);
        fresh.close();

        BodyDialog dialog = new BodyDialog(joi, armor);
        dialog.create();
        dialog.getNameField().setValue("street");
        assertThat(dialog.getNameField().isInvalid()).isTrue();
        assertThat(bodyService.find(armor.getId()).getName()).isEqualTo("Armor");
        // closed with the taken name in the field: the body keeps the one it had
        dialog.close();
        assertThat(bodyService.find(armor.getId()).getName()).isEqualTo("Armor");

        dialog = new BodyDialog(joi, bodyService.find(armor.getId()));
        dialog.create();
        dialog.getNameField().setValue("Plate");
        assertThat(dialog.getNameField().isInvalid()).isFalse();
        assertThat(bodyService.find(armor.getId()).getName()).isEqualTo("Plate");
        dialog.close();
    }

    @Test
    void herFirstBodyIsActiveAndSwitchingTellsHerOnceSheHasChatted() throws Exception {
        Body street = bodyService.create(joi, "Street");
        Body armor = bodyService.create(joi, "Armor");
        assertThat(bodyService.active(joi).getId()).isEqualTo(street.getId());

        assertThat(bodyService.activate(joi, armor)).isEmpty();
        assertThat(bodyService.active(joi).getId()).isEqualTo(armor.getId());
        assertThat(bodyService.find(street.getId()).isActive()).isFalse();

        chatted();
        assertThat(bodyService.activate(joi, armor)).isEmpty();
        List<CharacterEvent> events = bodyService.activate(joi, bodyService.find(street.getId()));
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getKind()).isEqualTo(JoiEvents.BODY_SWITCHED);
        assertThat(events.getFirst().getText()).isEqualTo("You were switched from your body Armor to Street.");

        events = bodyService.deleteBody(bodyService.find(street.getId()));
        assertThat(events).extracting(CharacterEvent::getText).containsExactly("You were taken out of your body: nobody can see you for now.");
        assertThat(bodyService.active(joi)).isNull();
        assertThat(bodyService.findForJoi(joi)).extracting(Body::getName).containsExactly("Armor");
        assertThat(queuedEventService.findWaiting(joi)).hasSize(2);
    }

    @Test
    void herFirstBodyTellsHerOnceSheHasChatted() throws Exception {
        chatted();
        Body street = bodyService.create(joi, "Street");
        assertThat(street.isActive()).isTrue();
        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getText)
                .containsExactly("You have a body now: Street.");
        bodyService.create(joi, "Armor");
        assertThat(queuedEventService.findWaiting(joi)).hasSize(1);
    }

    @Test
    void herPromptDescribesTheBodySheIsIn() throws Exception {
        assertThat(bodyService.prompt(joi)).isNull();
        Body bare = bodyService.create(joi, "Bare");
        assertThat(bodyService.prompt(joi)).isEqualTo("You are in your body \"Bare\". What you wear and how you look in it now, and your "
                + "stance, are told with the newest message, in [Your body now: ...].");
        assertThat(bodyService.state(joi)).isEqualTo("[Your body now: \nNobody has described how you look in it yet.]");
        bodyService.deleteBody(bare);
        Model ryuu = vrm("Ryuu");
        ryuu = modelService.find(ryuu.getId());
        ryuu.getCapabilityNames().put("key:Headgear/Hide Halo", "golden halo");
        ryuu.setAppearance("Silver hair, a black jacket & a \"halo\" that's gold.");
        ryuu.getPartShown().put("key:Headgear/Hide Halo", "A golden halo floats above you.");
        ryuu.getPartHidden().put("key:Headgear/Hide Halo", "Nothing floats above you.");
        modelService.save(ryuu);

        Body street = bodyService.create(joi, "Street");
        street.setModel(ryuu);
        bodyService.save(street);
        bodyService.create(joi, "Armor");

        assertThat(bodyService.prompt(joi)).isEqualTo("""
                You are in your body "Street". What you wear and how you look in it now, and your stance, are told with the newest message, \
                in [Your body now: ...].
                Expressions your face can show: happy.
                Parts you can switch: golden halo: shown or hidden.
                Your other bodies: Armor.""");
        assertThat(bodyService.state(joi)).isEqualTo("""
                [Your body now: Your parts: golden halo (shown).
                Silver hair, a black jacket & a "halo" that's gold.]""");
    }

    @Test
    void switchingAPartChangesHowSheLooksAndTellsHer() throws Exception {
        Model ryuu = vrm("Ryuu");
        ryuu = modelService.find(ryuu.getId());
        ryuu.getCapabilityNames().put("key:Headgear/Hide Halo", "golden halo");
        ryuu.setAppearance("Silver hair, a black jacket.");
        ryuu.getPartShown().put("key:Headgear/Hide Halo", "A golden halo floats above you.");
        ryuu.getPartHidden().put("key:Headgear/Hide Halo", "Nothing floats above you now.");
        ryuu = modelService.save(ryuu);
        Body street = bodyService.create(joi, "Street");
        street.setModel(ryuu);
        street = bodyService.save(street);
        chatted();

        BodyDialog dialog = new BodyDialog(joi, street);
        dialog.create();
        var select = dialog.getPartSelect("key:Headgear/Hide Halo");
        assertThat(select.getValue()).isEqualTo("shown");
        assertThat(select.getItemLabelGenerator().apply("shown")).isEqualTo("shown (default)");
        assertThat(dialog.getDescription().getValue()).isEqualTo("Silver hair, a black jacket.");

        // as the user picks it in the browser
        select.setValue("hidden");
        ComponentUtil.fireEvent(select, new AbstractField.ComponentValueChangeEvent<>(select, select, "shown", true));
        assertThat(dialog.getDescription().getValue()).isEqualTo("Silver hair, a black jacket. Nothing floats above you now.");
        assertThat(bodyService.find(street.getId()).partStateMap()).containsEntry("key:Headgear/Hide Halo", "hidden");
        // the system prompt stays as it was; the newest message says how she is now
        assertThat(bodyService.prompt(joi)).contains("Parts you can switch: golden halo: shown or hidden.")
                .doesNotContain("Nothing floats above you now.");
        assertThat(bodyService.state(joi)).contains("Your parts: golden halo (hidden).").contains("Nothing floats above you now.");
        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getKind, QueuedEvent::getText)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(JoiEvents.PART_SWITCHED,
                        "A part of you was switched: golden halo, now hidden. Nothing floats above you now."));

        // back to the default: nothing stored, and she is told again; the same state again tells nothing
        bodyService.switchPart(bodyService.find(street.getId()), "key:Headgear/Hide Halo", "shown");
        assertThat(bodyService.find(street.getId()).getPartStates()).isNull();
        assertThat(bodyService.switchPart(bodyService.find(street.getId()), "key:Headgear/Hide Halo", "shown")).isEmpty();
        assertThat(queuedEventService.findWaiting(joi)).hasSize(2);
    }

    @Test
    void hidingAPartTakesItsPartsWithItInOneEvent() throws Exception {
        Model ryuu = vrm("Ryuu");
        ryuu = modelService.find(ryuu.getId());
        // the halo is a shape key of the headgear, so it is part of it
        ryuu.getCapabilityNames().put("mesh:Headgear", "hat");
        ryuu.getCapabilityNames().put("key:Headgear/Hide Halo", "golden halo");
        ryuu.setDescribeToggles(List.of("mesh:Headgear", "key:Headgear/Hide Halo"));
        ryuu.setDescribeTogglesChosen(true);
        ryuu.getPartShown().put("mesh:Headgear", "A hat sits on your head.");
        ryuu.getPartHidden().put("mesh:Headgear", "Your head is bare.");
        ryuu = modelService.save(ryuu);
        Body street = bodyService.create(joi, "Street");
        street.setModel(ryuu);
        street = bodyService.save(street);
        chatted();

        assertThat(bodyService.switchPart(bodyService.find(street.getId()), "mesh:Headgear", "hidden")).hasSize(1);
        // the halo went with the hat: one event, the hat and what is gone with it
        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getText).containsExactly(
                "A part of you was switched: hat, now hidden. Your head is bare. With it, golden halo is gone from sight too.");

        // the halo switched under the hidden hat: it is not seen, and she is told so
        bodyService.switchPart(bodyService.find(street.getId()), "key:Headgear/Hide Halo", "hidden");
        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getText).last().isEqualTo(
                "A part of you was switched: golden halo, now hidden. It is not seen while hat is hidden.");

        // the hat back: the halo comes back as it was (hidden), so nothing else is said
        bodyService.switchPart(bodyService.find(street.getId()), "mesh:Headgear", "shown");
        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getText).last().isEqualTo(
                "A part of you was switched: hat, now shown. A hat sits on your head.");
    }
}
