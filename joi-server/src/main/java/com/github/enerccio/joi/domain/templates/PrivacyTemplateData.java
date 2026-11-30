package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.J_L;

/**
 * The data of the privacy mode's texts ({@code JoiPromptField.PRIVACY_PROMPT}, {@code PRIVACY_ENTERED}, {@code PRIVACY_LEFT}): when
 * it was turned on or off.
 */
public class PrivacyTemplateData extends JoiTemplateData {

    /**
     * When privacy mode was turned on (her system prompt, the note that it was entered) or off (the note that it was left), in words.
     * {@code {{at}}}, not {@code {{time}}}: that is the platform's macro of the current time, which would win.
     */
    @JoiTemplateDescription(loc = J_L.DESC_TEMPLATE_PRIVACY_TIME)
    private String at;

    public String getAt() {
        return at;
    }

    public void setAt(String at) {
        this.at = at;
    }
}
