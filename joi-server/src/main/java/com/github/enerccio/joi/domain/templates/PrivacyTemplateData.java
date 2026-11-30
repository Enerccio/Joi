package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.J_L;

/**
 * The data of the privacy mode's texts ({@code JoiPromptField.PRIVACY_PROMPT}, {@code PRIVACY_ENTERED}, {@code PRIVACY_LEFT}): when
 * it was turned on or off.
 */
public class PrivacyTemplateData extends JoiTemplateData {

    /** When privacy mode was turned on (her system prompt, the note that it was entered) or off (the note that it was left), in words. */
    @JoiTemplateDescription(loc = J_L.DESC_TEMPLATE_PRIVACY_TIME)
    private String time;

    public String getTime() {
        return time;
    }

    public void setTime(String time) {
        this.time = time;
    }
}
