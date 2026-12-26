package com.github.enerccio.joi.ui.workspace.parts;

import com.github.enerccio.llm.commons.ui.components.ApiAccessView;
import com.github.enerccio.joi.ui.settings.AppSettingsPanel;
import com.github.enerccio.joi.ui.extensions.ExtensionsPanel;
import com.github.enerccio.joi.ui.tabs.CoreTab;
import com.github.enerccio.joi.ui.tabs.OrderedTabs;
import com.github.enerccio.joi.ui.tabs.SettingsTabContributor;
import com.github.enerccio.joi.ui.tabs.TabContributors;
import com.github.enerccio.joi.ui.tabs.TabPlace;
import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.workspace.WorkspacePart;
import com.github.enerccio.llm.commons.UIConstants;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.LLMInteraction;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.github.enerccio.llm.commons.ui.dialogs.UserDialog;
import com.github.enerccio.llm.commons.ui.dialogs.permissions.PermissionsDialog;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.ui.workspace.parts.admin.CleanupPanel;
import com.github.enerccio.llm.commons.ui.workspace.parts.admin.DatabaseBackupPanel;
import com.github.enerccio.llm.commons.ui.workspace.parts.admin.GpuPanel;
import com.github.enerccio.llm.commons.ui.workspace.parts.admin.JobsPanel;
import com.github.enerccio.llm.commons.ui.workspace.parts.admin.ResourceGarbagePanel;
import com.github.enerccio.llm.commons.ui.workspace.parts.admin.UpdatePanel;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.TabSheet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The administration, for administrators only (the workspace adds it for them): the users of the installation, the GPUs with
 * their locks (the platform's {@link GpuPanel}), and the other tabs the platform has panels for, and what the application adds
 * ({@link SettingsTabContributor}). The users tab follows the one of Marginalia's admin page.
 */
@Configurable
public class AdminPart implements WorkspacePart {

    @Autowired
    private Localization loc;

    @Autowired
    private UserService userService;

    @Autowired
    private User currentUser;

    @Autowired
    private TabContributors contributors;

    private final GpuPanel gpuPanel = new GpuPanel();
    private final ApiAccessView apiAccessPanel = new ApiAccessView();
    private final AppSettingsPanel appSettingsPanel = new AppSettingsPanel();
    // the platform's panels, as in Marginalia's administration: backups of the database, the cleanup of what users
    // deleted (the trash of all of them, deleted for good), and the sweep of the files nothing points to
    private final DatabaseBackupPanel databaseBackupPanel = new DatabaseBackupPanel();
    private final CleanupPanel cleanupPanel = new CleanupPanel();
    private final ResourceGarbagePanel resourceGarbagePanel = new ResourceGarbagePanel();
    // the log of the jobs (what ran for whom, with the calls to models), after Marginalia's Jobs tab; what runs now is /jobs
    private final JobsPanel jobsPanel = new JobsPanel();
    // the extensions of the installation: model providers and the features that bring their own (the platform's OsgiService)
    private final ExtensionsPanel extensionsPanel = new ExtensionsPanel();
    // updating a Docker installation from its Git checkout through the update watcher on the host (the platform's UpdatePanel,
    // as Marginalia's Update tab); without the watcher it only shows the running version
    private final UpdatePanel updatePanel = new UpdatePanel();
    /** The panels of the tabs the application added. */
    private final List<SettingsTabContributor.Panel> added = new ArrayList<>();
    private Grid<User> usersGrid;
    private Button addUserButton;
    private TabSheet tabs;

    @Override
    public Component create() throws Exception {
        tabs = new TabSheet();
        tabs.setSizeFull();
        OrderedTabs ordered = new OrderedTabs();
        ordered.put(CoreTab.ADMIN_USERS, loc.getValue(J_L.LABEL_USERS), createUsers());
        ordered.put(CoreTab.ADMIN_GPUS, loc.getValue(L.LABEL_GPUS), gpuPanel.create());
        ordered.put(CoreTab.ADMIN_APP_SETTINGS, loc.getValue(J_L.LABEL_APP_SETTINGS), appSettingsPanel.create());
        ordered.put(CoreTab.ADMIN_API_ACCESS, loc.getValue(J_L.LABEL_API_ACCESS), apiAccessPanel);
        ordered.put(CoreTab.ADMIN_EXTENSIONS, loc.getValue(J_L.LABEL_EXTENSIONS), extensionsPanel.create());
        ordered.put(CoreTab.ADMIN_UPDATE, loc.getValue(J_L.LABEL_UPDATE), updatePanel.create());
        ordered.put(CoreTab.ADMIN_JOBS, loc.getValue(J_L.LABEL_JOBS), jobsPanel.create());
        ordered.put(CoreTab.ADMIN_DATABASE_BACKUPS, loc.getValue(J_L.LABEL_DATABASE_BACKUPS), databaseBackupPanel.create());
        ordered.put(CoreTab.ADMIN_CLEANUP, loc.getValue(J_L.LABEL_CLEANUP), cleanupPanel.create());
        ordered.put(CoreTab.ADMIN_RESOURCE_FILES, loc.getValue(J_L.LABEL_RESOURCE_FILES), resourceGarbagePanel.create());
        for (SettingsTabContributor.Tab tab : contributors.settingsTabs(TabPlace.ADMIN)) {
            SettingsTabContributor.Panel panel = tab.panel().get();
            added.add(panel);
            ordered.put(tab.order(), loc.getValue(tab.caption()), panel.create());
        }
        ordered.addTo(tabs);
        return tabs;
    }

    private Component createUsers() {
        VerticalLayout layout = new VerticalLayout();
        layout.setSizeFull();
        layout.setPadding(false);

        addUserButton = new Button(loc.getValue(J_L.LABEL_ADD_USER), Solid.PLUS_CIRCLE.create(), e -> openUserDialog(new User()));
        addUserButton.setThemeName("primary");
        HorizontalLayout header = new HorizontalLayout(addUserButton);
        header.setWidthFull();
        header.setJustifyContentMode(FlexComponent.JustifyContentMode.END);

        usersGrid = new Grid<>(User.class, false);
        usersGrid.setSizeFull();
        usersGrid.addColumn(User::getLogin)
                .setHeader(loc.getValue(L.LABEL_USERNAME))
                .setFlexGrow(1);
        usersGrid.addColumn(User::getFullName)
                .setHeader(loc.getValue(L.LABEL_USER_FULLNAME))
                .setFlexGrow(1);
        usersGrid.addColumn(user -> loc.getValue(user.isAdmin() ? L.LABEL_YES : L.LABEL_NO))
                .setHeader(loc.getValue(L.LABEL_ADMINISTRATOR))
                .setFlexGrow(0)
                .setWidth("150px");
        usersGrid.addComponentColumn(this::userActions)
                .setHeader("")
                .setFlexGrow(0)
                .setWidth(UIConstants.TOOL_COLUMN_SIZE_GIANT);

        layout.add(header, usersGrid);
        layout.setFlexGrow(1, usersGrid);
        return layout;
    }

    /** Edit, permissions and delete (not for the user themself). */
    private Component userActions(User user) {
        Button editButton = new Button(Solid.PEN.create(), e -> openUserDialog(user));
        editButton.setTooltipText(loc.getValue(L.LABEL_EDIT));

        Button permissionsButton = new Button(Solid.KEY.create(), e -> {
            PermissionsDialog dialog = new PermissionsDialog(user);
            dialog.create();
            dialog.open();
        });
        permissionsButton.setTooltipText(loc.getValue(L.LABEL_PERMISSIONS));

        Button deleteButton = new Button(Solid.TRASH.create(), e -> deleteUser(user));
        deleteButton.setThemeName("error tertiary");
        deleteButton.setTooltipText(loc.getValue(L.LABEL_DELETE));
        deleteButton.setEnabled(!user.getId().equals(currentUser.getId()));

        HorizontalLayout actions = new HorizontalLayout(editButton, permissionsButton, deleteButton);
        actions.setSpacing(true);
        return actions;
    }

    private void openUserDialog(User user) {
        UserDialog dialog = new UserDialog(user, false);
        dialog.setOnSave(this::refreshQuietly);
        dialog.create();
        dialog.open();
    }

    private void deleteUser(User user) {
        try {
            if (user.getId().equals(currentUser.getId())) {
                Notification.warning(loc.getValue(J_L.MSG_CANNOT_DELETE_SELF));
                return;
            }
            if (userService.isLastAdmin(user)) {
                Notification.warning(loc.getValue(L.MSG_CANNOT_DELETE_LAST_ADMIN));
                return;
            }
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
            return;
        }
        ConfirmDialog.show(loc.getValue(L.MSG_CONFIRM_DELETE), () -> {
            try {
                userService.deleteUser(user);
                refresh();
            } catch (Exception e) {
                UIUtils.internalServerError(loc, e);
            }
        });
    }

    @Override
    public void refresh() throws Exception {
        if (usersGrid == null) {
            return;
        }
        List<User> users = userService.findAll();
        users.sort(Comparator.comparing(User::getLogin, String.CASE_INSENSITIVE_ORDER));
        usersGrid.setItems(users);
        gpuPanel.refresh();
        for (SettingsTabContributor.Panel panel : added) {
            panel.refresh();
        }
        appSettingsPanel.refresh();
        databaseBackupPanel.refresh();
        cleanupPanel.refresh();
        resourceGarbagePanel.refresh();
        updatePanel.refresh();
    }

    private void refreshQuietly() {
        try {
            refresh();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** The App settings tab, for tests. */
    AppSettingsPanel getAppSettingsPanel() {
        return appSettingsPanel;
    }

    /**
     * The grid of the users, for tests.
     */
    Grid<User> getUsersGrid() {
        return usersGrid;
    }

    @Override
    public List<LLMInteract> getLLMChildren(boolean deep) {
        return List.of(gpuPanel, databaseBackupPanel, cleanupPanel, resourceGarbagePanel, updatePanel);
    }

    @Override
    public Map<String, LLMInteraction> getInteraction() {
        return LLMInteract.dialogButtons(addUserButton);
    }
}
