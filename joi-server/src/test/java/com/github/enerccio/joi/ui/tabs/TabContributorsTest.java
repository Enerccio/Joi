package com.github.enerccio.joi.ui.tabs;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How the added tabs are collected, with some and with none; which ones the application has is in {@link TabOrderTest}. */
class TabContributorsTest {

    private static TabContributors started(Object... contributors) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(beans);
        beans.addBeanPostProcessor(autowired);
        for (int i = 0; i < contributors.length; i++) {
            beans.registerSingleton("contributor" + i, contributors[i]);
        }
        beans.registerBeanDefinition("tabs", new RootBeanDefinition(TabContributors.class));
        beans.preInstantiateSingletons();
        return beans.getBean(TabContributors.class);
    }

    private static JoiDialogContributor dialog(int... orders) {
        return () -> java.util.Arrays.stream(orders).mapToObj(order -> new JoiDialogContributor.Tab(order, _ -> null)).toList();
    }

    private static SettingsTabContributor settings(TabPlace place, int order) {
        return () -> List.of(new SettingsTabContributor.Tab(place, order, null, () -> null));
    }

    private static WorkspaceContributor workspace(int order) {
        return new WorkspaceContributor() {
            @Override
            public int order() {
                return order;
            }

            @Override
            public List<Tab> tabs() {
                return List.of();
            }
        };
    }

    @Test
    void withNoneThereAreOnlyTheCoresTabs() {
        TabContributors none = started();
        assertThat(none.dialogTabs()).isEmpty();
        assertThat(none.workspace()).isEmpty();
        assertThat(none.settingsTabs(TabPlace.ADMIN)).isEmpty();
    }

    @Test
    void theTabsOfAPlaceAreThoseOfEveryContributor() {
        // the same number in two places is no clash
        TabContributors some = started(dialog(301, 302), dialog(303), workspace(301), settings(TabPlace.ADMIN, 301), settings(TabPlace.USER_SETTINGS, 302));
        assertThat(some.dialogTabs()).extracting(JoiDialogContributor.Tab::order).containsExactlyInAnyOrder(301, 302, 303);
        assertThat(some.settingsTabs(TabPlace.ADMIN)).extracting(SettingsTabContributor.Tab::order).containsExactly(301);
        assertThat(some.settingsTabs(TabPlace.USER_SETTINGS)).extracting(SettingsTabContributor.Tab::order).containsExactly(302);
    }

    @Test
    void twoTabsWithOneNumberDoNotStart() {
        assertThatThrownBy(() -> started(dialog(301), dialog(301))).isInstanceOf(IllegalStateException.class).hasMessageContaining("order 301");
        assertThatThrownBy(() -> started(workspace(801), workspace(801))).isInstanceOf(IllegalStateException.class).hasMessageContaining("WORKSPACE");
        assertThatThrownBy(() -> started(settings(TabPlace.ADMIN, 501), settings(TabPlace.ADMIN, 501))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aTabInThePlaceOfOneOfTheCoreDoesNotStart() {
        assertThatThrownBy(() -> started(dialog(CoreTab.DIALOG_CHATS.order()))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DIALOG_CHATS");
    }
}
