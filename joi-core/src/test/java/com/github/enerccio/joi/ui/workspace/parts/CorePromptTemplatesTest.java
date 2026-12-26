package com.github.enerccio.joi.ui.workspace.parts;

import java.util.LinkedHashMap;
import java.util.Map;

/** The prompt templates of the core, alone in an application. */
class CorePromptTemplatesTest extends PromptTemplatesTestBase {

    /** The stored attributes with the labels, in the order of the tabs. A name here never changes: users have texts under it. */
    private static final Map<String, String> TEMPLATES = new LinkedHashMap<>();

    static {
        TEMPLATES.put("masterTemplate", "Master system template");
        TEMPLATES.put("summaryPrompt", "Conversation summary prompt");
        TEMPLATES.put("daySummaryPrompt", "Day summary prompt");
        TEMPLATES.put("weekSummaryPrompt", "Week summary prompt");
        TEMPLATES.put("monthSummaryPrompt", "Month summary prompt");
        TEMPLATES.put("yearSummaryPrompt", "Year summary prompt");
        TEMPLATES.put("summaryEvent", "Summary made (event)");
        TEMPLATES.put("privacyPrompt", "Privacy mode (in her system prompt while it is on)");
        TEMPLATES.put("privacyEntered", "Privacy mode turned on (in place of the private messages, for an external model)");
        TEMPLATES.put("privacyLeft", "Privacy mode turned off (after the private messages, for an external model)");
        TEMPLATES.put("factsPrompt", "Memories prompt (facts to remember)");
        TEMPLATES.put("bodyPrompt", "Body section (the body she is in, put into {{#body}})");
        TEMPLATES.put("bodyState", "Her body now (what she wears, how she looks, her stance: added to the newest message only, so a change does not make the model read her history again)");
        TEMPLATES.put("selfImagePrompt", "Appearance prompt (a model described from its snapshots)");
        TEMPLATES.put("partImagePrompt", "Part prompt (a toggle described from close-ups, shown and hidden)");
        TEMPLATES.put("outfitImagePrompt", "Outfit prompt (an outfit described from the renders of the model in it)");
        TEMPLATES.put("messageStamp", "Time of a message (the line before a message of the user or an event: when it was said)");
        TEMPLATES.put("recalledMemories", "Memories that fit a message (added to the message of the user)");
        TEMPLATES.put("imageNote", "An image of the user, for a chat model that cannot see (added to the message of the user)");
        TEMPLATES.put("toolImages", "The pictures of her tools' results (a file, a screenshot; in a message after the results)");
        TEMPLATES.put("imageDescriptionPrompt", "Describing an image of the user (the request to a model that can see, for a chat model that cannot)");
        TEMPLATES.put("partRequestEvent", "Asked to change a part (the event when her personality lets her decide on it)");
        TEMPLATES.put("deliveryLostNote", "A reply cut off (the note before the next message when a device lost its connection while her reply was delivered)");
    }

    CorePromptTemplatesTest() {
        super(TEMPLATES);
    }
}
