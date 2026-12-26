package com.github.enerccio.joi.domain.persona;

import com.github.enerccio.joi.defaults.JoiDefaults;
import com.github.enerccio.joi.domain.templates.BodyTemplateData;
import com.github.enerccio.joi.domain.templates.ChatTemplateData;
import com.github.enerccio.joi.domain.templates.DaySummaryTemplateData;
import com.github.enerccio.joi.domain.templates.DeliveryLostTemplateData;
import com.github.enerccio.joi.domain.templates.FactsTemplateData;
import com.github.enerccio.joi.domain.templates.ImageDescriptionTemplateData;
import com.github.enerccio.joi.domain.templates.ImageNoteTemplateData;
import com.github.enerccio.joi.domain.templates.MessageStampTemplateData;
import com.github.enerccio.joi.domain.templates.OutfitImageTemplateData;
import com.github.enerccio.joi.domain.templates.PartImageTemplateData;
import com.github.enerccio.joi.domain.templates.PartRequestTemplateData;
import com.github.enerccio.joi.domain.templates.PeriodSummaryTemplateData;
import com.github.enerccio.joi.domain.templates.PrivacyTemplateData;
import com.github.enerccio.joi.domain.templates.RecalledMemoriesTemplateData;
import com.github.enerccio.joi.domain.templates.SelfImageTemplateData;
import com.github.enerccio.joi.domain.templates.SummaryEventTemplateData;
import com.github.enerccio.joi.domain.templates.SummaryTemplateData;
import com.github.enerccio.joi.domain.templates.ToolImagesTemplateData;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.llm.commons.domain.templates.TemplateData;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The core's own prompt templates: her system prompt and what is put into it, the summaries, privacy mode, her body, the messages. Their
 * numbers are 100 apart, so that an application puts its own between them ({@link PromptFieldContributor}).
 */
public enum JoiPromptField implements PromptField {
    MASTER_TEMPLATE(100, "masterTemplate", ChatTemplateData.class, J_L.LABEL_MASTER_TEMPLATE,
            PersonaAttributes::getMasterTemplate, PersonaAttributes::setMasterTemplate, JoiDefaults::masterTemplate),
    SUMMARY_PROMPT(200, "summaryPrompt", SummaryTemplateData.class, J_L.LABEL_SUMMARY_PROMPT,
            PersonaAttributes::getSummaryPrompt, PersonaAttributes::setSummaryPrompt, JoiDefaults::summaryPrompt),
    DAY_SUMMARY_PROMPT(300, "daySummaryPrompt", DaySummaryTemplateData.class, J_L.LABEL_DAY_SUMMARY_PROMPT,
            PersonaAttributes::getDaySummaryPrompt, PersonaAttributes::setDaySummaryPrompt, JoiDefaults::daySummaryPrompt),
    WEEK_SUMMARY_PROMPT(400, "weekSummaryPrompt", PeriodSummaryTemplateData.class, J_L.LABEL_WEEK_SUMMARY_PROMPT,
            PersonaAttributes::getWeekSummaryPrompt, PersonaAttributes::setWeekSummaryPrompt, JoiDefaults::weekSummaryPrompt),
    MONTH_SUMMARY_PROMPT(500, "monthSummaryPrompt", PeriodSummaryTemplateData.class, J_L.LABEL_MONTH_SUMMARY_PROMPT,
            PersonaAttributes::getMonthSummaryPrompt, PersonaAttributes::setMonthSummaryPrompt, JoiDefaults::monthSummaryPrompt),
    YEAR_SUMMARY_PROMPT(600, "yearSummaryPrompt", PeriodSummaryTemplateData.class, J_L.LABEL_YEAR_SUMMARY_PROMPT,
            PersonaAttributes::getYearSummaryPrompt, PersonaAttributes::setYearSummaryPrompt, JoiDefaults::yearSummaryPrompt),
    SUMMARY_EVENT(700, "summaryEvent", SummaryEventTemplateData.class, J_L.LABEL_SUMMARY_EVENT,
            PersonaAttributes::getSummaryEvent, PersonaAttributes::setSummaryEvent, JoiDefaults::summaryEvent),
    PRIVACY_PROMPT(800, "privacyPrompt", PrivacyTemplateData.class, J_L.LABEL_PRIVACY_PROMPT,
            PersonaAttributes::getPrivacyPrompt, PersonaAttributes::setPrivacyPrompt, JoiDefaults::privacyPrompt),
    PRIVACY_ENTERED(900, "privacyEntered", PrivacyTemplateData.class, J_L.LABEL_PRIVACY_ENTERED,
            PersonaAttributes::getPrivacyEntered, PersonaAttributes::setPrivacyEntered, JoiDefaults::privacyEntered),
    PRIVACY_LEFT(1000, "privacyLeft", PrivacyTemplateData.class, J_L.LABEL_PRIVACY_LEFT,
            PersonaAttributes::getPrivacyLeft, PersonaAttributes::setPrivacyLeft, JoiDefaults::privacyLeft),
    FACTS_PROMPT(1100, "factsPrompt", FactsTemplateData.class, J_L.LABEL_FACTS_PROMPT,
            PersonaAttributes::getFactsPrompt, PersonaAttributes::setFactsPrompt, JoiDefaults::factsPrompt),
    BODY_PROMPT(1200, "bodyPrompt", BodyTemplateData.class, J_L.LABEL_BODY_PROMPT,
            PersonaAttributes::getBodyPrompt, PersonaAttributes::setBodyPrompt, JoiDefaults::bodyPrompt),
    BODY_STATE(1300, "bodyState", BodyTemplateData.class, J_L.LABEL_BODY_STATE,
            PersonaAttributes::getBodyState, PersonaAttributes::setBodyState, JoiDefaults::bodyState),
    SELF_IMAGE_PROMPT(1400, "selfImagePrompt", SelfImageTemplateData.class, J_L.LABEL_SELF_IMAGE_PROMPT,
            PersonaAttributes::getSelfImagePrompt, PersonaAttributes::setSelfImagePrompt, JoiDefaults::selfImagePrompt),
    PART_IMAGE_PROMPT(1500, "partImagePrompt", PartImageTemplateData.class, J_L.LABEL_PART_IMAGE_PROMPT,
            PersonaAttributes::getPartImagePrompt, PersonaAttributes::setPartImagePrompt, JoiDefaults::partImagePrompt),
    OUTFIT_IMAGE_PROMPT(1600, "outfitImagePrompt", OutfitImageTemplateData.class, J_L.LABEL_OUTFIT_IMAGE_PROMPT,
            PersonaAttributes::getOutfitImagePrompt, PersonaAttributes::setOutfitImagePrompt, JoiDefaults::outfitImagePrompt),
    MESSAGE_STAMP(2200, "messageStamp", MessageStampTemplateData.class, J_L.LABEL_MESSAGE_STAMP,
            PersonaAttributes::getMessageStamp, PersonaAttributes::setMessageStamp, JoiDefaults::messageStamp),
    RECALLED_MEMORIES(2300, "recalledMemories", RecalledMemoriesTemplateData.class, J_L.LABEL_RECALLED_MEMORIES,
            PersonaAttributes::getRecalledMemories, PersonaAttributes::setRecalledMemories, JoiDefaults::recalledMemories),
    IMAGE_NOTE(2400, "imageNote", ImageNoteTemplateData.class, J_L.LABEL_IMAGE_NOTE,
            PersonaAttributes::getImageNote, PersonaAttributes::setImageNote, JoiDefaults::imageNote),
    TOOL_IMAGES(2500, "toolImages", ToolImagesTemplateData.class, J_L.LABEL_TOOL_IMAGES,
            PersonaAttributes::getToolImages, PersonaAttributes::setToolImages, JoiDefaults::toolImages),
    IMAGE_DESCRIPTION_PROMPT(2600, "imageDescriptionPrompt", ImageDescriptionTemplateData.class, J_L.LABEL_IMAGE_DESCRIPTION_PROMPT,
            PersonaAttributes::getImageDescriptionPrompt, PersonaAttributes::setImageDescriptionPrompt, JoiDefaults::imageDescriptionPrompt),
    PART_REQUEST_EVENT(2700, "partRequestEvent", PartRequestTemplateData.class, J_L.LABEL_PART_REQUEST_EVENT,
            PersonaAttributes::getPartRequestEvent, PersonaAttributes::setPartRequestEvent, JoiDefaults::partRequestEvent),
    DELIVERY_LOST_NOTE(3400, "deliveryLostNote", DeliveryLostTemplateData.class, J_L.LABEL_DELIVERY_LOST_NOTE,
            PersonaAttributes::getDeliveryLostNote, PersonaAttributes::setDeliveryLostNote, JoiDefaults::deliveryLostNote);

    private final Definition definition;

    JoiPromptField(int order, String templateName, Class<? extends TemplateData> dataClass, J_L label, Function<PersonaAttributes, String> get,
                   BiConsumer<PersonaAttributes, String> set, Function<JoiDefaults, String> fallback) {
        definition = new Definition(order, templateName, dataClass, label, get, set, fallback);
    }

    @Override
    public Definition definition() {
        return definition;
    }
}
