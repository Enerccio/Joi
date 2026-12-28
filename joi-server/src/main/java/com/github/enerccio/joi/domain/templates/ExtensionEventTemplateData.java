package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.A_L;

/**
 * The data of {@code AssistantPromptField.EXTENSION_EVENT}: what she is told when an extension reports something
 * ({@code JoiExtensionContext.tell}): an alert she set, a change it saw.
 */
public class ExtensionEventTemplateData extends JoiTemplateData {

    /** The name of the extension: the caption of its settings, else its bundle's name. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_EXTENSION_SOURCE)
    private String source;

    /** What it reports, as the extension wrote it (not {@code summary} or {@code description}: macros the platform swallows). */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_EXTENSION_REPORT)
    private String report;

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getReport() {
        return report;
    }

    public void setReport(String report) {
        this.report = report;
    }
}
