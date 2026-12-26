package com.github.enerccio.joi.ui.workspace;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.tabs.CoreTab;
import com.github.enerccio.joi.ui.tabs.TabContributors;
import com.github.enerccio.joi.ui.tabs.WorkspaceContributor;
import com.github.enerccio.joi.ui.workspace.parts.*;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.RestorableState;
import com.github.enerccio.llm.commons.ui.dialogs.UserDialog;
import com.github.enerccio.llm.commons.ui.widgets.HTabSheet;
import com.github.enerccio.llm.commons.ui.widgets.LanguageSelector;
import com.github.enerccio.llm.commons.ui.widgets.ThemeSwitch;
import com.github.enerccio.llm.commons.ui.workspace.BaseWorkspace;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasEnabled;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.Tab;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Joi's page after the login: the parts as tabs on the left, under them the Administration button (for
 * administrators; it shows the admin part in place of the tabs' content, as Marginalia's workspace does) and the account
 * actions (language, theme, password, logout). Its {@link com.github.enerccio.llm.commons.ui.Restorable} state is the selected tab and the state of the
 * parts, kept in the user setting by {@link WorkspaceAutosave}.
 */
@Configurable
public class JoiWorkspace implements BaseWorkspace {

    @Autowired
    private Localization loc;

    @Autowired
    private UserService userService;

    @Autowired
    private User currentUser;

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private TabContributors contributors;

    private HTabSheet tabs;

    // the parts under the keys of the stored state; a key never changes. The parts the application adds and the admin
    // part come in create(), the latter for administrators only (asked of AdminGuard: the session's user does not carry
    // the flag); it has no tab but the button above the account actions.
    private final Map<String, WorkspacePart> partsByKey = new LinkedHashMap<>();
    {
        partsByKey.put("jois", new JoisPart());
        partsByKey.put("bodies", new BodiesPart());
        partsByKey.put("animations", new AnimationsPart());
        partsByKey.put("animation-packs", new AnimationPacksPart());
        partsByKey.put("models", new AIPart());
        partsByKey.put("trash", new TrashPart(this));
        partsByKey.put("settings", new UserSettingsPart(this));
    }

    private final Map<Tab, WorkspacePart> tabToPart = new HashMap<>();
    private final Map<WorkspacePart, Component> partComponents = new LinkedHashMap<>();
    private final WorkspaceAutosave autosave = new WorkspaceAutosave(this);

    private WorkspacePart activePart;
    private AdminPart adminPart;
    private Component adminComponent;
    private Button adminButton;
    private Button logoutButton;
    private Button changePasswordButton;
    private LanguageSelector languageSelector;
    private boolean navigationLocked;
    private Runnable onLogout;

    @Override
    public Component create() throws Exception {
        VerticalLayout layout = new VerticalLayout();
        layout.setSizeFull();

        tabs = new HTabSheet();
        tabs.setSizeFull();
        tabs.setTabsWidth("260px");
        tabs.setTabsMaxWidth("300px");
        layout.add(tabs);

        Map<Integer, List<WorkspaceContributor.Tab>> byOrder = new TreeMap<>();
        byOrder.put(CoreTab.WORKSPACE_JOIS.order(), coreTab("jois", PartIcon.JOI, J_L.LABEL_JOIS));
        byOrder.put(CoreTab.WORKSPACE_BODIES.order(), coreTab("bodies", PartIcon.BODIES, J_L.LABEL_BODIES));
        byOrder.put(CoreTab.WORKSPACE_ANIMATIONS.order(), coreTab("animations", PartIcon.ANIMATIONS, J_L.LABEL_ANIMATIONS));
        byOrder.put(CoreTab.WORKSPACE_ANIMATION_PACKS.order(), coreTab("animation-packs", PartIcon.ANIMATION_PACKS, J_L.LABEL_ANIMATION_PACKS));
        byOrder.put(CoreTab.WORKSPACE_MODELS.order(), coreTab("models", PartIcon.MODELS, J_L.LABEL_MODELS));
        byOrder.put(CoreTab.WORKSPACE_TRASH.order(), coreTab("trash", PartIcon.TRASH, L.LABEL_TRASH));
        byOrder.put(CoreTab.WORKSPACE_SETTINGS.order(), coreTab("settings", PartIcon.SETTINGS, J_L.LABEL_USER_SETTINGS));
        // what the application adds now; a tab it has later shows in the next workspace
        for (WorkspaceContributor contributor : contributors.workspace()) {
            byOrder.put(contributor.order(), contributor.tabs());
        }
        for (List<WorkspaceContributor.Tab> group : byOrder.values()) {
            for (WorkspaceContributor.Tab tab : group) {
                addTab(tab);
            }
        }
        if (adminGuard.isAdmin()) {
            adminPart = new AdminPart();
            partsByKey.put("admin", adminPart);
            adminComponent = adminPart.create();
            partComponents.put(adminPart, adminComponent);
        }

        tabs.setFooterComponent(createFooter());
        tabs.addSelectedChangeListener(e -> {
            if (activePart != null) {
                try {
                    activePart.onTabClosed();
                } catch (Exception ex) {
                    UIUtils.internalServerError(loc, ex);
                }
            }
            activePart = tabToPart.get(e.getSelectedTab());
            if (activePart != null) {
                try {
                    activePart.onTabSwitched();
                } catch (Exception ex) {
                    UIUtils.internalServerError(loc, ex);
                }
            }
            autosave();
        });
        activePart = tabToPart.get(tabs.getSelectedTab());
        return layout;
    }

    private List<WorkspaceContributor.Tab> coreTab(String key, PartIcon icon, LocalizationKey caption) {
        return List.of(new WorkspaceContributor.Tab(key, icon, loc.getValue(caption), partsByKey.get(key)));
    }

    private void addTab(WorkspaceContributor.Tab added) throws Exception {
        WorkspacePart part = added.part();
        partsByKey.put(added.key(), part);
        Component content = part.create();
        partComponents.put(part, content);

        HorizontalLayout header = new HorizontalLayout(added.icon().create(), new Span(added.caption()));
        header.setAlignItems(Alignment.CENTER);
        header.setSpacing(true);

        Tab tab = tabs.add(header, content);
        tabToPart.put(tab, part);
    }

    private Component createFooter() {
        VerticalLayout footer = new VerticalLayout();
        footer.setPadding(false);
        footer.setSpacing(true);
        footer.setWidthFull();

        if (adminPart != null) {
            adminButton = new Button(loc.getValue(J_L.LABEL_ADMIN), PartIcon.ADMIN.create());
            adminButton.setWidthFull();
            adminButton.addClickListener(e -> openAdmin());
            footer.add(adminButton);
        }

        languageSelector = new LanguageSelector();
        languageSelector.setWidthFull();
        HorizontalLayout languageRow = new HorizontalLayout(languageSelector, new ThemeSwitch());
        languageRow.setWidthFull();
        languageRow.setPadding(false);
        languageRow.setAlignItems(Alignment.END);
        languageRow.setFlexGrow(1, languageSelector);
        footer.add(languageRow);

        changePasswordButton = new Button(loc.getValue(L.LABEL_CHANGE_PASSWORD), Solid.KEY.create());
        changePasswordButton.setWidthFull();
        changePasswordButton.addClickListener(e -> {
            try {
                UserDialog dialog = new UserDialog(userService.find(currentUser.getId()), true);
                dialog.setSelfEdit(true);
                dialog.create();
                dialog.open();
            } catch (Exception ex) {
                UIUtils.internalServerError(loc, ex);
            }
        });
        footer.add(changePasswordButton);

        if (onLogout != null) {
            logoutButton = new Button(loc.getValue(J_L.LABEL_LOGOUT), Solid.SIGN_OUT_ALT.create());
            logoutButton.setWidthFull();
            logoutButton.addClickListener(e -> onLogout.run());
            footer.add(logoutButton);
        }
        return footer;
    }

    /**
     * Shows the admin part in place of the selected tab, what the Administration button does.
     */
    public void openAdmin() {
        if (adminPart == null || activePart == adminPart) {
            return;
        }
        // deselects the tab: the listener closes the part of the tab
        tabs.setCustomContent(adminComponent);
        activePart = adminPart;
        try {
            adminPart.onTabSwitched();
        } catch (Exception ex) {
            UIUtils.internalServerError(loc, ex);
        }
        autosave();
    }

    @Override
    public void refresh() throws Exception {
        for (WorkspacePart part : partsByKey.values()) {
            part.refresh();
        }
    }

    @Override
    public void setNavigationLocked(boolean locked) {
        navigationLocked = locked;
        Tab selected = tabs.getSelectedTab();
        for (Tab tab : tabToPart.keySet()) {
            tab.setEnabled(!locked || tab.equals(selected));
        }
        for (HasEnabled control : new HasEnabled[]{adminButton, languageSelector, changePasswordButton, logoutButton}) {
            if (control != null) {
                control.setEnabled(!locked);
            }
        }
    }

    @Override
    public boolean isNavigationLocked() {
        return navigationLocked;
    }

    @Override
    public void autosave() {
        autosave.save();
    }

    @Override
    public void restoreAutosaved() {
        autosave.restore();
    }

    @Override
    public Runnable getOnLogout() {
        return onLogout;
    }

    @Override
    public void setOnLogout(Runnable onLogout) {
        this.onLogout = onLogout;
    }

    /**
     * The part of the selected tab.
     */
    public WorkspacePart getActivePart() {
        return activePart;
    }

    /**
     * The part stored under the key ({@code "jois"}, {@code "models"}, {@code "settings"}, {@code "admin"}), null for an unknown key (or the admin part of a user
     * who is not an administrator).
     */
    public WorkspacePart getPart(String key) {
        return partsByKey.get(key);
    }

    @Override
    public List<LLMInteract> getLLMChildren(boolean deep) {
        return LLMInteract.parts(new LinkedHashMap<>(partComponents), activePart, deep);
    }

    @Override
    public JsonObject storeState() {
        JsonObject state = new JsonObject();
        JsonObject parts = new JsonObject();
        WorkspacePart selected = activePart;
        partsByKey.forEach((key, part) -> {
            RestorableState.put(parts, key, part.storeState());
            if (part == selected) {
                state.addProperty("tab", key);
            }
        });
        RestorableState.put(state, "parts", parts);
        return state;
    }

    @Override
    public void restoreState(JsonObject self) {
        JsonObject parts = RestorableState.object(self, "parts");
        partsByKey.forEach((key, part) -> {
            JsonObject partState = RestorableState.object(parts, key);
            if (partState != null) {
                part.restoreState(partState);
            }
        });
        WorkspacePart part = partsByKey.get(RestorableState.string(self, "tab"));
        if (part != null && part == adminPart) {
            openAdmin();
        } else if (part != null) {
            tabToPart.forEach((tab, candidate) -> {
                if (candidate == part && !tab.equals(tabs.getSelectedTab())) {
                    tabs.setSelectedTab(tab);
                }
            });
        }
    }
}
