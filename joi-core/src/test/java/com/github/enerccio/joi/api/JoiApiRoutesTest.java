package com.github.enerccio.joi.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How the routes of the API are found and which ones cannot stand together; what the application answers is in {@link JoiApiTest}. */
class JoiApiRoutesTest {

    private static final JoiApiRoute.Handler ONE = (_, _, _, _) -> {
    };
    private static final JoiApiRoute.Handler TWO = (_, _, _, _) -> {
    };

    private static JoiApiRoutes started(Object... routes) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(beans);
        beans.addBeanPostProcessor(autowired);
        for (int i = 0; i < routes.length; i++) {
            beans.registerSingleton("route" + i, routes[i]);
        }
        beans.registerBeanDefinition("routes", new RootBeanDefinition(JoiApiRoutes.class));
        beans.preInstantiateSingletons();
        return beans.getBean(JoiApiRoutes.class);
    }

    /** The calls, each {@code METHOD path}. */
    private static JoiApiRoute route(JoiApiRoute.Handler handler, String... calls) {
        List<JoiApiRoute.Endpoint> endpoints = Arrays.stream(calls).map(call -> call.split(" "))
                .map(call -> new JoiApiRoute.Endpoint(call[0], call[1], handler)).toList();
        return () -> endpoints;
    }

    private static JoiApiOpenRoute open(String root) {
        return new JoiApiOpenRoute() {
            @Override
            public String root() {
                return root;
            }

            @Override
            public void handle(ApiCall call, String path, ApiSink sink) {
            }
        };
    }

    @Test
    void aCallIsAnsweredByTheRouteOfItsMethodAndPath() {
        JoiApiRoutes routes = started(route(ONE, "GET jois/*", "GET jois/*/chat"), route(TWO, "GET jois/*/tasks", "PUT jois/*"));
        assertThat(routes.find("get", List.of("jois", "a"))).isSameAs(ONE);
        assertThat(routes.find("PUT", List.of("jois", "a"))).isSameAs(TWO);
        assertThat(routes.find("GET", List.of("jois", "a", "tasks"))).isSameAs(TWO);
        assertThat(routes.find("GET", List.of("jois", "a", "body"))).isNull();
        assertThat(routes.find("GET", List.of("jois"))).isNull();
        assertThat(routes.find("POST", List.of("jois", "a", "chat"))).isNull();
        assertThat(routes.open("jois")).isNull();
    }

    @Test
    void twoRoutesOfOneCallDoNotStart() {
        assertThatThrownBy(() -> started(route(ONE, "GET jois/*/chat"), route(TWO, "GET jois/*/chat"))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GET jois/*/chat");
        // neither do two that some call could be both of
        assertThatThrownBy(() -> started(route(ONE, "GET jois/*"), route(TWO, "GET jois/all"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> started(route(ONE, "GET jois/all/*"), route(TWO, "GET jois/*/chat"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aRouteOfTheAdministrationOrOfEverythingDoesNotStart() {
        assertThatThrownBy(() -> started(route(ONE, "GET admin/users"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> started(route(ONE, "GET */chat"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void whatNeedsNoCredentialsIsApartFromTheRest() {
        JoiApiOpenRoute hooks = open("hooks");
        assertThat(started(route(ONE, "GET jois"), hooks).open("hooks")).isSameAs(hooks);
        assertThatThrownBy(() -> started(route(ONE, "GET jois/*"), open("jois"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> started(open("hooks"), open("hooks"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> started(open("admin"))).isInstanceOf(IllegalStateException.class);
    }
}
