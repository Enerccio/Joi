package com.github.enerccio.joi.ui.tools;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.domain.extensions.ExtensionSettingsService;
import com.github.enerccio.joi.domain.extensions.ExtensionSettingsService.Place;
import com.github.enerccio.joi.domain.extensions.JoiExtensions;
import com.github.enerccio.joi.domain.tools.ToolScope;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.extensions.ExtensionHook;
import com.github.enerccio.joi.extensions.ExtensionConfig;
import com.github.enerccio.joi.extensions.ExtensionSetting;
import com.github.enerccio.joi.extensions.ExtensionSettings;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.AssistantCssStyles;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.Autocomplete;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.textfield.TextFieldBase;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.vaadin.flow.server.VaadinRequest;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The settings the loaded extensions ask for ({@link ExtensionSettings}) in one place of the chain: the administrator's (Administration
 * → Tools), the user's (User Settings → Tools) or an assistant's (her dialog → Tasks → Extension settings, after {@link #load}; there
 * each section also shows the addresses of the extension's hooks for her, {@link ExtensionHook}, to paste into the other application).
 * A section per extension: its fields (a secret is never shown again: its field says
 * whether one is saved, and an empty field keeps it), Save, and Remove, which takes the place's settings away (the user's then
 * inherit the administrator's). Shows the extensions that were loaded when the page was made; nothing when none asks for settings.
 */
@Configurable
public class ExtensionSettingsPanel {

    @Autowired
    private Localization loc;

    @Autowired
    private JoiExtensions extensions;

    @Autowired
    private ExtensionSettingsService settingsService;

    @Autowired
    private ApiAccessService apiAccessService;

    private final ToolScope scope;
    private VerticalLayout layout;
    /** The fields of each extension, by its symbolic name and the key of the setting. */
    private final Map<String, Map<String, TextFieldBase<?, String>>> fields = new LinkedHashMap<>();
    /** The addresses of the hooks of each extension, by its symbolic name and the hook's name (her place only). */
    private final Map<String, Map<String, TextField>> hookFields = new LinkedHashMap<>();
    /** The assistant of her place, null elsewhere. */
    private Joi joi;

    public ExtensionSettingsPanel(ToolScope scope) {
        this.scope = scope;
    }

    public Component create() {
        layout = new VerticalLayout();
        layout.setPadding(false);
        layout.addClassName(AssistantCssStyles.EXTENSION_SETTINGS);
        for (Map.Entry<String, ExtensionSettings> entry : extensions.allSettings()) {
            layout.add(section(entry.getKey(), entry.getValue()));
        }
        layout.setVisible(!fields.isEmpty());
        refresh();
        return layout;
    }

    private Component section(String owner, ExtensionSettings settings) {
        VerticalLayout section = new VerticalLayout(new H4(settings.caption()));
        section.setPadding(false);
        if (settings.description() != null) {
            Span description = new Span(settings.description());
            description.addClassName(CssStyles.HINT_TEXT);
            section.add(description);
        }
        Span help = new Span(loc.getValue(switch (scope) {
            case APP -> A_L.HELP_EXTENSION_SETTINGS_APP;
            case USER -> A_L.HELP_EXTENSION_SETTINGS_USER;
            case JOI -> A_L.HELP_EXTENSION_SETTINGS_JOI;
        }));
        help.addClassName(CssStyles.HINT_TEXT);
        section.add(help);
        FormLayout form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1), new FormLayout.ResponsiveStep("40em", 2));
        Map<String, TextFieldBase<?, String>> own = new LinkedHashMap<>();
        for (ExtensionSetting setting : settings.fields()) {
            TextFieldBase<?, String> field;
            if (setting.secret()) {
                PasswordField password = new PasswordField(setting.label());
                // "off" is ignored on a password field: the browser would fill in a saved password, and Save would store it
                password.setAutocomplete(Autocomplete.NEW_PASSWORD);
                field = password;
            } else {
                field = new TextField(setting.label());
            }
            field.setWidthFull();
            if (setting.description() != null) {
                field.setTooltipText(setting.description());
            }
            own.put(setting.key(), field);
            form.add(field);
        }
        fields.put(owner, own);
        if (scope == ToolScope.JOI) {
            Map<String, TextField> addresses = new LinkedHashMap<>();
            for (ExtensionHook hook : extensions.hooks(owner)) {
                TextField address = new TextField(hook.label());
                address.setReadOnly(true);
                address.setWidthFull();
                address.addClassName(AssistantCssStyles.EXTENSION_HOOK);
                address.setHelperText(hook.description() != null ? hook.description() : loc.getValue(A_L.HELP_EXTENSION_HOOK));
                address.addFocusListener(_ -> address.getElement().executeJs("this.inputElement.select()"));
                addresses.put(hook.name(), address);
                section.add(address);
            }
            hookFields.put(owner, addresses);
        }
        Button save = new Button(loc.getValue(L.LABEL_SAVE), Solid.SAVE.create(), _ -> save(owner));
        save.setThemeName("primary");
        Button remove = new Button(loc.getValue(A_L.LABEL_REMOVE_EXTENSION_SETTINGS), Solid.TRASH.create(),
                _ -> ConfirmDialog.show(loc.getValue(L.MSG_CONFIRM_DELETE), () -> clear(owner)));
        section.add(form, new HorizontalLayout(save, remove));
        return section;
    }

    /** Shows the assistant's place (her dialog). */
    public void load(Joi joi) {
        this.joi = joi;
        refresh();
    }

    /** The assistant the place is of: hers in her place, else nobody's. */
    private Joi joi() {
        return scope == ToolScope.JOI ? joi : null;
    }

    /** The server's address as another application reaches it: the public address of the API, else the one the browser used. */
    private String server() {
        String publicUrl = apiAccessService.configuration().getPublicUrl();
        if (StringUtils.isNotBlank(publicUrl)) {
            return StringUtils.removeEnd(publicUrl, "/");
        }
        VaadinRequest request = VaadinRequest.getCurrent();
        String host = request == null ? null : request.getHeader("Host");
        return host == null ? "" : (request.isSecure() ? "https://" : "http://") + host + request.getContextPath();
    }

    /** Shows what is stored now. */
    public void refresh() {
        if (scope == ToolScope.JOI && (joi == null || joi.getUuid() == null)) {
            return;
        }
        if (scope == ToolScope.JOI) {
            String server = server();
            hookFields.forEach((owner, addresses) -> addresses.forEach((name, address) ->
                    address.setValue(server + JoiExtensions.hookPath(owner, name, joi.getUuid()))));
        }
        for (Map.Entry<String, Map<String, TextFieldBase<?, String>>> entry : fields.entrySet()) {
            try {
                ExtensionSettings settings = settingsService.declared(entry.getKey());
                Place place = settingsService.place(scope, joi(), entry.getKey());
                // what is in force where this place sets nothing: the places after it (the user's, the administrator's)
                ExtensionConfig inForce = scope == ToolScope.APP ? ExtensionConfig.empty() : settingsService.resolve(joi(), entry.getKey());
                for (Map.Entry<String, TextFieldBase<?, String>> field : entry.getValue().entrySet()) {
                    String key = field.getKey();
                    TextFieldBase<?, String> input = field.getValue();
                    ExtensionSetting setting = settings == null ? null : settings.field(key);
                    boolean secret = setting != null && setting.secret();
                    boolean here = secret ? place.secrets().contains(key) : place.values().containsKey(key);
                    ToolScope from = here ? null : inForce.from().get(key);
                    String elsewhere = from == ToolScope.USER ? loc.getValue(A_L.HELP_EXTENSION_SETTING_FROM_USER)
                            : from == ToolScope.APP ? loc.getValue(A_L.HELP_EXTENSION_SETTING_FROM_APP) : null;
                    if (secret) {
                        input.clear();
                        input.setHelperText(here ? loc.getValue(A_L.HELP_WEB_PROXY_AUTH_SAVED) : elsewhere);
                    } else {
                        input.setValue(place.values().getOrDefault(key, ""));
                        // the value in force, greyed out, as her About tab shows the user's settings
                        input.setPlaceholder(elsewhere == null ? null : inForce.value(key));
                        input.setHelperText(elsewhere);
                    }
                }
            } catch (Exception e) {
                UIUtils.internalServerError(loc, e);
            }
        }
    }

    /** Saves the extension's section (its Save button). */
    public void save(String owner) {
        try {
            ExtensionSettings settings = settingsService.declared(owner);
            if (settings == null) {
                Notification.error(loc.getValue(A_L.MSG_EXTENSION_NOT_LOADED));
                return;
            }
            Map<String, String> values = new LinkedHashMap<>();
            Map<String, String> secrets = new LinkedHashMap<>();
            fields.get(owner).forEach((key, field) -> {
                ExtensionSetting setting = settings.field(key);
                if (setting == null) {
                    return;
                }
                if (setting.secret()) {
                    if (!field.isEmpty()) {
                        secrets.put(key, field.getValue());
                    }
                } else {
                    values.put(key, field.getValue());
                }
            });
            settingsService.save(scope, joi(), owner, values, secrets);
            refresh();
            Notification.success(loc.getValue(J_L.MSG_SETTINGS_SAVED));
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private void clear(String owner) {
        try {
            settingsService.clear(scope, joi(), owner);
            refresh();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** Whether any extension asks for settings (the panel shows something). */
    public boolean hasSettings() {
        return !fields.isEmpty();
    }

    /** The address of a hook in her place, for tests. */
    public TextField getHookField(String owner, String name) {
        Map<String, TextField> own = hookFields.get(owner);
        return own == null ? null : own.get(name);
    }

    /** The field of a setting, for tests. */
    public TextFieldBase<?, String> getField(String owner, String key) {
        Map<String, TextFieldBase<?, String>> own = fields.get(owner);
        return own == null ? null : own.get(key);
    }
}
