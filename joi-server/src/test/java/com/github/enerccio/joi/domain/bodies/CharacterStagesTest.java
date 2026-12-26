package com.github.enerccio.joi.domain.bodies;

import com.github.enerccio.joi.domain.model.impl.Joi;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A character is shown on every stage of the application, or on none. The frames of the nodes are in {@code NodeServiceTest}. */
class CharacterStagesTest {

    private final List<String> told = new ArrayList<>();

    private record Stage(String name, int places, List<String> told) implements CharacterStage {

        @Override
        public int animate(Joi joi, String animation, String title) {
            told.add(name + " animate " + animation + " " + title);
            return places;
        }

        @Override
        public int express(Joi joi, String expression, Double weight, Double seconds) {
            told.add(name + " express " + expression + " " + weight + " " + seconds);
            return places;
        }

        @Override
        public void bodyChanged(Joi joi, String profile) {
            told.add(name + " body " + profile);
        }

        @Override
        public void mood(Joi joi) {
            told.add(name + " mood");
        }

        @Override
        public void stance(Joi joi) {
            told.add(name + " stance");
        }

        @Override
        public void privacy(Joi joi) {
            told.add(name + " privacy");
        }
    }

    private static CharacterStages stages(CharacterStage... stages) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(beans);
        beans.addBeanPostProcessor(autowired);
        for (int i = 0; i < stages.length; i++) {
            beans.registerSingleton("stage" + i, stages[i]);
        }
        beans.registerBeanDefinition("stages", new RootBeanDefinition(CharacterStages.class));
        return beans.getBean(CharacterStages.class);
    }

    private static void showEverything(CharacterStages stages) {
        stages.bodyChanged(new Joi(), "work");
        stages.mood(new Joi());
        stages.stance(new Joi());
        stages.privacy(new Joi());
    }

    @Test
    void withNoStageSheIsShownNowhere() {
        CharacterStages none = stages();
        assertThat(none.animate(new Joi(), "a1", "Wave")).isZero();
        assertThat(none.express(new Joi(), "happy", null, null)).isZero();
        showEverything(none);
    }

    @Test
    void everyStageIsToldAndThePlacesAreAddedUp() {
        CharacterStages both = stages(new Stage("nodes", 2, told), new Stage("page", 1, told));
        assertThat(both.animate(new Joi(), "a1", "Wave")).isEqualTo(3);
        assertThat(both.express(new Joi(), "happy", 0.5, 4.0)).isEqualTo(3);
        showEverything(both);
        assertThat(told).containsExactly("nodes animate a1 Wave", "page animate a1 Wave", "nodes express happy 0.5 4.0", "page express happy 0.5 4.0",
                "nodes body work", "page body work", "nodes mood", "page mood", "nodes stance", "page stance", "nodes privacy", "page privacy");
    }
}
