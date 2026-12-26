package com.github.enerccio.joi.domain.chat.turn;

import com.github.enerccio.llm.commons.domain.service.CancellationToken;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How the providers of her functions are ordered and asked; which ones the application has is in {@code ToolsGoldenTest}. */
class TurnToolProvidersTest {

    private final List<Integer> asked = new ArrayList<>();
    private final CancellationToken token = new CancellationToken();

    private class Provider implements TurnToolProvider {

        private final int order;

        Provider(int order) {
            this.order = order;
        }

        @Override
        public int order() {
            return order;
        }

        @Override
        public void collect(TurnControllerEvent event) throws Exception {
            asked.add(order);
        }
    }

    private TurnToolProviders started(TurnToolProvider... providers) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(beans);
        beans.addBeanPostProcessor(autowired);
        for (int i = 0; i < providers.length; i++) {
            beans.registerSingleton("provider" + i, providers[i]);
        }
        beans.registerBeanDefinition("providers", new RootBeanDefinition(TurnToolProviders.class));
        beans.preInstantiateSingletons();
        return beans.getBean(TurnToolProviders.class);
    }

    private TurnControllerEvent event() {
        return (TurnControllerEvent) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {TurnControllerEvent.class},
                (_, method, _) -> method.getName().equals("getCancellationToken") ? token : null);
    }

    @Test
    void theyAreAskedByTheirNumberNotByTheOrderOfTheBeans() {
        started(new Provider(300), new Provider(100), new Provider(200)).collect(event());
        assertThat(asked).containsExactly(100, 200, 300);
    }

    @Test
    void twoWithOneNumberDoNotStart() {
        assertThatThrownBy(() -> started(new Provider(100), new Provider(200), new Provider(100)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("order 100").hasMessageContaining(Provider.class.getName());
    }

    @Test
    void oneThatFailsIsLeftOut() {
        started(new Provider(100), new Provider(200) {
            @Override
            public void collect(TurnControllerEvent event) throws Exception {
                throw new Exception("broken");
            }
        }, new Provider(300)).collect(event());
        assertThat(asked).containsExactly(100, 300);
    }

    @Test
    void aStoppedTurnAsksNoMore() {
        started(new Provider(100) {
            @Override
            public void collect(TurnControllerEvent event) throws Exception {
                super.collect(event);
                token.cancel();
            }
        }, new Provider(200)).collect(event());
        assertThat(asked).containsExactly(100);
    }
}
