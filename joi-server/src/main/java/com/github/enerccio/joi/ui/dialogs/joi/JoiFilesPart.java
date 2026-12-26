package com.github.enerccio.joi.ui.dialogs.joi;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualEntry;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.widgets.WorkspaceBrowser;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/**
 * The Files tab: her workspace, the files she keeps between her turns and her tasks write into. The platform's
 * {@link WorkspaceBrowser} on the same file system her functions use (the same limits, the same lock): browse, read, download,
 * upload, create a folder, delete, clear. What the user puts here, she can read. Each row has a lock that marks the file or folder
 * private (only her turns in privacy mode see it, {@link JoiWorkspaceService#setPrivate}).
 */
@Configurable
public class JoiFilesPart implements JoiDialogPart {

    @Autowired
    private Localization loc;

    @Autowired
    private JoiWorkspaceService workspaceService;

    private Joi joi;
    private WorkspaceBrowser browser;
    private boolean built;

    @Override
    public J_L caption() {
        return J_L.LABEL_FILES;
    }

    @Override
    public Component create() {
        Span hint = new Span(loc.getValue(A_L.HELP_FILES_TAB));
        hint.addClassName(CssStyles.HINT_TEXT);
        // a task may change the files while they are looked at: the file system has a lock, so the browser is never only to look at
        browser = new WorkspaceBrowser(new WorkspaceBrowser.Source() {
            @Override
            public VirtualFileSystem open() throws Exception {
                return workspaceService.open(joi);
            }

            @Override
            public void clear() throws Exception {
                workspaceService.clear(joi);
            }

            @Override
            public WorkspaceLimits limits() {
                try {
                    return workspaceService.limits();
                } catch (Exception e) {
                    return WorkspaceLimits.DEFAULT;
                }
            }

            @Override
            public List<Component> actions(VirtualEntry entry, Runnable refresh) {
                return List.of(lockButton(entry));
            }
        }, () -> false);
        browser.setPhone(UIUtils.isPhone());
        // its content is built in load: the browser lists the files as it is built, and before load there is no assistant
        VerticalLayout layout = new VerticalLayout(hint, browser);
        layout.setSizeFull();
        layout.setPadding(false);
        layout.expand(browser);
        return layout;
    }

    @Override
    public void load(Joi joi) {
        this.joi = joi;
        if (!built) {
            built = true;
            browser.create();
        } else {
            browser.refresh();
        }
    }

    @Override
    public void shown() {
        if (built) {
            browser.refresh();
        }
    }

    /** The lock of a row: shows whether the file or folder is private and switches its mark. */
    Button lockButton(VirtualEntry entry) {
        Button button = new Button();
        button.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        showLock(button, entry);
        button.addClickListener(event -> {
            try {
                workspaceService.setPrivate(joi, entry.path(), !workspaceService.isMarkedPrivate(joi, entry.path()));
            } catch (IllegalArgumentException e) {
                Notification.warning(e.getMessage());
                browser.refresh();
            } catch (Exception e) {
                UIUtils.internalServerError(loc, e);
            }
            showLock(button, entry);
        });
        return button;
    }

    private void showLock(Button button, VirtualEntry entry) {
        boolean marked;
        boolean inherited;
        try {
            marked = workspaceService.isMarkedPrivate(joi, entry.path());
            inherited = !marked && workspaceService.isPrivate(joi, entry.path());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
            return;
        }
        var icon = (marked || inherited ? Solid.LOCK : Solid.LOCK_OPEN).create();
        if (marked || inherited) {
            icon.addClassName(JoiCssStyles.PRIVATE_LOCK);
        }
        button.setIcon(icon);
        String text = loc.getValue(inherited ? A_L.LABEL_FILE_PRIVATE_FOLDER : marked ? A_L.LABEL_FILE_MAKE_PUBLIC : A_L.LABEL_FILE_MAKE_PRIVATE);
        button.setTooltipText(text);
        button.setAriaLabel(text);
        // a mark of a folder above it is taken away there
        button.setEnabled(!inherited);
    }

    /** The browser, for tests. */
    public WorkspaceBrowser getBrowser() {
        return browser;
    }
}
