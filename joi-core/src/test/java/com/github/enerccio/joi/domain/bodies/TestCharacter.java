package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.Body;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.ModelService;

import java.io.File;
import java.nio.file.Files;

/** A character who has everything her functions work with, so that all of them are offered to her. */
public final class TestCharacter {

    private TestCharacter() {
    }

    /**
     * Gives her two bodies: Street, the active one, with the expression happy, a part to switch (the golden halo) and the outfit Casual, and
     * Spare; and her user the animation Wave.
     *
     * @return the active body
     */
    public static Body embody(Joi joi, ModelService modelService, BodyService bodyService, AnimationPackService packService) throws Exception {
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
        return bodyService.find(street.getId());
    }
}
