package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.A_L;

/**
 * The data of {@code AssistantPromptField.ALERT_EVENT}: what she is told when an alert of hers goes off ({@code AlertService}).
 */
public class AlertEventTemplateData extends JoiTemplateData {

    /** Her note: what the alert is for. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_ALERT_NOTE)
    private String note;

    /** The function and its arguments ({@code lingollm_usage {"days":1}}), null for a reminder. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_ALERT_FUNCTION)
    private String function;

    /** What the function answered, null when there is none or it failed. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_ALERT_RESULT)
    private String result;

    /** Why it failed, null when it worked. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_ALERT_ERROR)
    private String error;

    /** When it was due, when it goes off late (the server was down then); null otherwise. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_ALERT_DUE)
    private String due;

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getFunction() {
        return function;
    }

    public void setFunction(String function) {
        this.function = function;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public String getDue() {
        return due;
    }

    public void setDue(String due) {
        this.due = due;
    }
}
