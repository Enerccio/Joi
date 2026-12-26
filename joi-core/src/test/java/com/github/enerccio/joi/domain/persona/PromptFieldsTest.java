package com.github.enerccio.joi.domain.persona;

import com.github.enerccio.joi.domain.templates.ChatTemplateData;
import com.github.enerccio.joi.loc.J_L;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How the prompt templates of an application stand among the core's, and an application with none; Joi's are in {@code PromptTemplatesTest}. */
class PromptFieldsTest {

    private static PromptFields started(PromptField... added) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(beans);
        beans.addBeanPostProcessor(autowired);
        for (int i = 0; i < added.length; i++) {
            PromptField field = added[i];
            beans.registerSingleton("contributor" + i, (PromptFieldContributor) () -> List.of(field));
        }
        beans.registerBeanDefinition("fields", new RootBeanDefinition(PromptFields.class));
        beans.preInstantiateSingletons();
        return beans.getBean(PromptFields.class);
    }

    private static PromptField field(int order, String name) {
        PromptField.Definition definition = new PromptField.Definition(order, name, ChatTemplateData.class, J_L.LABEL_MASTER_TEMPLATE,
                PersonaAttributes::getMasterTemplate, PersonaAttributes::setMasterTemplate, _ -> "");
        return () -> definition;
    }

    @Test
    void withNoneThereAreTheCoresInTheirOrder() {
        assertThat(started().all()).containsExactly(JoiPromptField.values());
    }

    @Test
    void anAddedOneStandsWhereItsNumberSays() {
        PromptField last = field(9000, "last");
        PromptField second = field(150, "second");
        List<PromptField> all = started(last, second).all();
        assertThat(all).hasSize(JoiPromptField.values().length + 2);
        assertThat(all.subList(0, 3)).containsExactly(JoiPromptField.MASTER_TEMPLATE, second, JoiPromptField.SUMMARY_PROMPT);
        assertThat(all.getLast()).isSameAs(last);
    }

    @Test
    void twoWithOneNumberOrOneNameDoNotStart() {
        assertThatThrownBy(() -> started(field(150, "one"), field(150, "two"))).isInstanceOf(IllegalStateException.class).hasMessageContaining("150");
        assertThatThrownBy(() -> started(field(JoiPromptField.BODY_STATE.order(), "one"))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BODY_STATE");
        assertThatThrownBy(() -> started(field(150, "bodyState"))).isInstanceOf(IllegalStateException.class).hasMessageContaining("bodyState");
    }
}
