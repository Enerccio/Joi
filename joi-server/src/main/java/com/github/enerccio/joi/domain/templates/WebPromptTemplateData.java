package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.A_L;

/**
 * The data of the section of her system prompt about the web ({@code AssistantPromptField.WEB_PROMPT}), rendered only when she can search
 * in this turn: the name of each way to search that she is offered, empty when she is not.
 */
public class WebPromptTemplateData extends JoiTemplateData {

    /** Her own search in her turn ({@code search_web_now}), when offered. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_WEB_SEARCH_NOW)
    private String searchNow;

    /** Whether her own search needs the user's approval each time: non-empty when it does. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_WEB_SEARCH_NOW_ASKS)
    private String searchNowAsks;

    /** The research task of the stronger model ({@code web_search}), when offered. */
    @AssistantTemplateDescription(loc = A_L.DESC_TEMPLATE_WEB_RESEARCH)
    private String research;

    public String getSearchNow() {
        return searchNow;
    }

    public void setSearchNow(String searchNow) {
        this.searchNow = searchNow;
    }

    public String getSearchNowAsks() {
        return searchNowAsks;
    }

    public void setSearchNowAsks(String searchNowAsks) {
        this.searchNowAsks = searchNowAsks;
    }

    public String getResearch() {
        return research;
    }

    public void setResearch(String research) {
        this.research = research;
    }
}
