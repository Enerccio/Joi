package com.github.enerccio.joi.domain.events;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the core gets back of an event it reports, with an application that takes it and with one that does not. */
class EventSinksTest {

    private final NewEvent event = new NewEvent(null, JoiEvents.RENAMED, new Date(), "You are now called Mira.", new JsonObject());

    private static EventSinks sinks(EventSink... sinks) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(beans);
        beans.addBeanPostProcessor(autowired);
        for (int i = 0; i < sinks.length; i++) {
            beans.registerSingleton("sink" + i, sinks[i]);
        }
        beans.registerBeanDefinition("sinks", new RootBeanDefinition(EventSinks.class));
        return beans.getBean(EventSinks.class);
    }

    private record Kept(String getKind, String getText) implements CharacterEvent {
    }

    @Test
    void withNoSinkNothingHappens() throws Exception {
        assertThat(sinks().report(event)).isEmpty();
    }

    @Test
    void theCallerGetsWhatTheSinkKeeps() throws Exception {
        assertThat(sinks(e -> new Kept(e.kind(), e.text())).report(event)).contains(new Kept(JoiEvents.RENAMED, "You are now called Mira."));
        // she was told at once: there is nothing to take out
        assertThat(sinks(_ -> null).report(event)).isEmpty();
    }

    @Test
    void aSinkThatFailsFailsTheChangeThatIsReported() {
        assertThatThrownBy(() -> sinks(_ -> {
            throw new IllegalStateException("no room");
        }).report(event)).hasMessage("no room");
    }
}
