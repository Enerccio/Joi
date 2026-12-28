package com.github.enerccio.joi.ui.dialogs.joi;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.service.JoiService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.ui.dialogs.JoiDialog;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/** The Events tab: her upcoming events, the oldest (told first) first, and the delete of one, only of hers. */
class JoiEventsPartTest extends PlatformTestBase {

    @Autowired
    private JoiService joiService;
    @Autowired
    private QueuedEventService queuedEventService;

    private UI ui;

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
        ui = null;
    }

    private JoiEventsPart events(Joi joi) throws Exception {
        JoiDialog dialog = new JoiDialog(joiService.find(joi.getId()));
        dialog.create();
        return dialog.part(JoiEventsPart.class);
    }

    private QueuedEvent event(Joi joi, String kind, long at, boolean handled) throws Exception {
        QueuedEvent event = new QueuedEvent();
        event.setJoi(joi);
        event.setKind(kind);
        event.setOccurredAt(new Date(at));
        event.setText("Event " + kind);
        event.setHandled(handled);
        return queuedEventService.save(event);
    }

    @Test
    void withNoDeviceConnectedNobodyIsGreetedAndTheEventsWait() throws Exception {
        Joi joi = joiService.create("Mira");
        event(joi, "outfit.added", System.currentTimeMillis(), false);
        JoiEventsPart part = events(joi);
        part.greet();
        assertThat(queuedEventService.findWaiting(joi)).hasSize(1);
    }

    @Test
    void theUpcomingEventsAreListedOldestFirstAndOneIsDeleted() throws Exception {
        Joi joi = joiService.create("Mira");
        Joi other = joiService.create("Kairo");
        JoiEventsPart part = events(joi);
        assertThat(part.getShown()).isEmpty();

        long now = System.currentTimeMillis();
        event(joi, "model.added", now - 1000, false);
        QueuedEvent first = event(joi, "outfit.added", now - 5000, false);
        event(joi, "body.added", now - 9000, true);
        QueuedEvent foreign = event(other, "model.added", now - 3000, false);

        part.shown();
        assertThat(part.getShown()).extracting(QueuedEvent::getKind).containsExactly("outfit.added", "model.added");
        assertThat(part.getList().getChildren().count()).isEqualTo(2);

        // only the deleted card goes: the other is the same component (the list is not rebuilt, so it keeps where it was scrolled to)
        var kept = part.getList().getChildren().toList().get(1);
        part.deleteForTest(part.getShown().getFirst());
        assertThat(part.getShown()).extracting(QueuedEvent::getKind).containsExactly("model.added");
        assertThat(part.getList().getChildren().toList()).containsExactly(kept);
        assertThat(queuedEventService.findWaiting(joi)).extracting(QueuedEvent::getKind).containsExactly("model.added");
        assertThat(queuedEventService.deleteUpcoming(joi, first.getUuid())).isFalse();

        // another assistant's event is not hers to delete
        assertThat(queuedEventService.deleteUpcoming(joi, foreign.getUuid())).isFalse();
        assertThat(queuedEventService.findWaiting(other)).hasSize(1);
        // the dialog opened again shows what is left
        assertThat(events(joi).getShown()).extracting(QueuedEvent::getKind).containsExactly("model.added");
    }
}
