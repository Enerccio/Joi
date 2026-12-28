package com.github.enerccio.joi.domain.events;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the assistant does with an event the core reports, while no node is connected (with one: {@code NodeServiceTest}).
 */
class QueuedEventSinkTest extends PlatformTestBase {

    private static final Date AT = new Date(1_800_000_000_000L);

    @Autowired
    private EventSinks eventSinks;
    @Autowired
    private QueuedEventService queuedEvents;
    @Autowired
    private JoiService joiService;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private Joi joi;

    @BeforeEach
    void setUp() throws Exception {
        login();
        joi = joiService.create("Mira");
    }

    private static JsonObject outfits(String id) {
        JsonObject payload = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(id);
        payload.add("outfits", ids);
        return payload;
    }

    @Test
    void anEventWaitsAsItWasReportedUntilItIsMarkedDelivered() throws Exception {
        CharacterEvent kept = eventSinks.report(NewEvent.change(joi, JoiEvents.MOOD_CHANGED, AT, "Your mood is happy.", null, "happy")).orElseThrow();
        assertThat(kept).isInstanceOf(QueuedEvent.class);
        assertThat(queuedEvents.findWaiting(joi)).singleElement().satisfies(waiting -> {
            assertThat(waiting.getUuid()).isEqualTo(((QueuedEvent) kept).getUuid());
            assertThat(waiting.getKind()).isEqualTo(JoiEvents.MOOD_CHANGED);
            assertThat(waiting.getOccurredAt()).hasSameTimeAs(AT);
            assertThat(waiting.getText()).isEqualTo("Your mood is happy.");
            assertThat(waiting.getPayload()).isEqualTo("{\"from\":null,\"to\":\"happy\"}");
        });
        queuedEvents.markDelivered((QueuedEvent) kept, null);
        assertThat(queuedEvents.findWaiting(joi)).isEmpty();
    }

    @Test
    void whatIsNewToHerIsAddedToTheOneThatWaits() throws Exception {
        CharacterEvent first = eventSinks.report(new NewEvent(joi, JoiEvents.BODY_ADDED, AT, "A new outfit: Casual.", outfits("casual"))).orElseThrow();
        CharacterEvent second = eventSinks.report(new NewEvent(joi, JoiEvents.BODY_ADDED, AT, "A new outfit: Swim.", outfits("swim"))).orElseThrow();
        assertThat(((QueuedEvent) second).getUuid()).isEqualTo(((QueuedEvent) first).getUuid());
        assertThat(queuedEvents.findWaiting(joi)).singleElement().satisfies(waiting -> {
            assertThat(waiting.getText()).isEqualTo("A new outfit: Casual.\nA new outfit: Swim.");
            assertThat(waiting.getPayload()).isEqualTo("{\"outfits\":[\"casual\",\"swim\"]}");
        });
        // any other kind waits beside the ones before it
        eventSinks.report(NewEvent.change(joi, JoiEvents.RENAMED, AT, "You are now called Mira.", "Joi", "Mira"));
        eventSinks.report(NewEvent.change(joi, JoiEvents.RENAMED, AT, "You are now called Kairo.", "Mira", "Kairo"));
        assertThat(queuedEvents.findWaiting(joi)).hasSize(3);
    }

    @Test
    void aSummaryWaitsWhenNoNodeIsConnected() throws Exception {
        assertThat(eventSinks.report(new NewEvent(joi, JoiEvents.SUMMARY_CREATED, AT, "[Memory] the day.", new JsonObject()))).isPresent();
        assertThat(queuedEvents.findWaiting(joi)).extracting(QueuedEvent::getKind).containsExactly(JoiEvents.SUMMARY_CREATED);
    }

    @Test
    void anEventIsUndoneWithTheChangeItIsAbout() throws Exception {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            try {
                eventSinks.report(NewEvent.change(joi, JoiEvents.RENAMED, AT, "You are now called Mira.", "Joi", "Mira"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            status.setRollbackOnly();
        });
        assertThat(queuedEvents.findWaiting(joi)).isEmpty();
    }
}
