package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.bodies.RecordingStage;
import com.github.enerccio.joi.domain.bodies.TestCharacter;
import com.github.enerccio.joi.domain.chat.turn.TurnInput;
import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.Body;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** What the application's stage is told while a character talks and changes, and what she is told of being seen or not. */
class CharacterOnStageTest extends PlatformTestBase {

    @Autowired
    private RecordingStage stage;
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

    private Joi joi;
    private Body body;
    private String wave;

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.create("Mira");
        joi.setChatModel(createAI().getId());
        joi = joiService.save(joi);
        body = TestCharacter.embody(joi, modelService, bodyService, packService);
        wave = bodyService.animations(body).stream().map(AnimationPack::getUuid).findFirst().orElseThrow();
    }

    /** She calls the function in a turn; what the stage was told meanwhile. The model is given the result with its next request. */
    private List<String> calls(String function, String arguments) throws Exception {
        int before = stage.of(joi).size();
        llm.enqueue(MockLLMResponse.text("Look.").andToolCall(function, arguments).andToolCall("list_outfits", "{}"), MockLLMResponse.text("There."));
        chatService.chat(joiService.find(joi.getId()), new TurnInput("Go on", null, false, false), null).get(30, TimeUnit.SECONDS);
        return stage.of(joi).subList(before, stage.of(joi).size());
    }

    private String result() {
        return llm.getCompletionRequests().getLast().getRawBody();
    }

    @Test
    void aGestureAndAnExpressionAreShownAndSheIsToldWhetherAnybodySawThem() throws Exception {
        assertThat(calls("play_animation", "{\"animation\":\"Wave\"}")).containsExactly("animate " + wave + " Wave");
        assertThat(result()).contains("You are not shown anywhere now, nobody saw it.");

        stage.show(joi, 2);
        assertThat(calls("play_animation", "{\"animation\":\"Wave\"}")).containsExactly("animate " + wave + " Wave");
        assertThat(result()).contains("You played Wave.");
        assertThat(calls("set_expression", "{\"expression\":\"happy\"}")).containsExactly("express happy null null");
        assertThat(result()).contains("You show happy.");
    }

    @Test
    void whatSheHoldsAndWearsIsToldWhenItChanges() throws Exception {
        assertThat(calls("set_stance", "{\"animation\":\"Wave\"}")).containsExactly("stance");
        // no gesture plays while she holds it
        assertThat(calls("play_animation", "{\"animation\":\"Wave\"}")).isEmpty();
        assertThat(calls("end_stance", "{}")).containsExactly("stance");

        assertThat(calls("change_body_part", "{\"part\":\"golden halo\",\"state\":\"hidden\"}")).containsExactly("body default");
        // the default profile's body is also that of a profile without one of its own: told for all of them
        assertThat(calls("switch_body", "{\"body\":\"Spare\"}")).containsExactly("body null");
    }
}
