package com.github.enerccio.joi.ui.settings;

import com.github.enerccio.joi.domain.service.JoiAppSettingsService;
import com.github.enerccio.joi.domain.settings.AssistantAppSettings;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.ui.tabs.SettingsFieldsContributor;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.textfield.IntegerField;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/** Administration → App settings: the limits of the assistants' workspaces and how long a file she offers can be downloaded ({@link AssistantAppSettings}). */
@Configurable
public class WorkspaceLimitFields implements SettingsFieldsContributor.AppFields {

    @Autowired
    private Localization loc;

    @Autowired
    private JoiAppSettingsService appSettingsService;

    private IntegerField maxFileKb;
    private IntegerField maxTotalKb;
    private IntegerField maxFiles;
    private IntegerField maxImageKb;
    private IntegerField maxArchiveKb;
    private IntegerField fileOfferHours;

    @Override
    public List<Component> create() {
        H4 title = new H4(loc.getValue(A_L.LABEL_WORKSPACE_LIMITS));
        Span help = new Span(loc.getValue(A_L.HELP_WORKSPACE_LIMITS));
        help.addClassName(CssStyles.HINT_TEXT);
        maxFileKb = limit(A_L.LABEL_WORKSPACE_MAX_FILE);
        maxTotalKb = limit(A_L.LABEL_WORKSPACE_MAX_TOTAL);
        maxFiles = limit(A_L.LABEL_WORKSPACE_MAX_FILES);
        maxImageKb = limit(A_L.LABEL_WORKSPACE_MAX_IMAGE);
        maxArchiveKb = limit(A_L.LABEL_WORKSPACE_MAX_ARCHIVE);
        fileOfferHours = limit(A_L.LABEL_FILE_OFFER_HOURS);
        fileOfferHours.setHelperText(loc.getValue(A_L.HELP_FILE_OFFER_HOURS));
        return List.of(title, help, maxFileKb, maxTotalKb, maxFiles, maxImageKb, maxArchiveKb, fileOfferHours);
    }

    private IntegerField limit(A_L label) {
        IntegerField field = new IntegerField(loc.getValue(label));
        field.setMin(0);
        field.setStepButtonsVisible(true);
        field.setWidth("20em");
        return field;
    }

    /** Shows the limits as they are now (the defaults for what was never set). */
    @Override
    public void refresh() throws Exception {
        AssistantAppSettings stored = appSettingsService.part(AssistantAppSettings.class, AssistantAppSettings.DEFAULT);
        WorkspaceLimits limits = stored.workspaceLimits();
        maxFileKb.setValue(kilobytes(limits.maxFileBytes()));
        maxTotalKb.setValue(kilobytes(limits.maxTotalBytes()));
        maxFiles.setValue(limits.maxFiles());
        maxImageKb.setValue(kilobytes(limits.maxImageBytes()));
        maxArchiveKb.setValue(kilobytes(limits.maxArchiveBytes()));
        fileOfferHours.setValue(stored.fileOfferHoursOrDefault());
    }

    @Override
    public void save() throws Exception {
        appSettingsService.savePart(new AssistantAppSettings(bytes(maxFileKb), bytes(maxTotalKb), number(maxFiles), bytes(maxImageKb),
                bytes(maxArchiveKb), number(fileOfferHours)));
    }

    private static int kilobytes(long bytes) {
        return (int) Math.min(Integer.MAX_VALUE, bytes / 1024);
    }

    private static long bytes(IntegerField field) {
        return field.getValue() == null ? 0 : field.getValue() * 1024L;
    }

    private static int number(IntegerField field) {
        return field.getValue() == null ? 0 : field.getValue();
    }

    // for tests

    public IntegerField getMaxFileKb() {
        return maxFileKb;
    }

    public IntegerField getMaxFiles() {
        return maxFiles;
    }
}
