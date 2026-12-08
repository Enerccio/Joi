package com.github.enerccio.joi.domain.model.impl;

import com.github.enerccio.joi.domain.animations.AnimationRoles;
import com.github.enerccio.joi.domain.persona.MoodSetting;
import com.github.enerccio.joi.domain.persona.PersonaAttributes;
import com.github.enerccio.joi.domain.persona.PersonalitySetting;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * An assistant of a user (see {@code DESIGN.md} → Several assistants): the owner of her conversation
 * ({@link ChatMessage}), her memory ({@link Memory}, {@link Summary}) and her tasks ({@link JoiTask}).
 * <p>
 * Her template attributes ({@link PersonaAttributes}: her name, what she calls the user, the prompts, the
 * personality, the moods, the models, the voice) are extended attributes and the first link of the chain of a
 * setting: a blank one is not set, and the user's setting, then the built-in default, is used. So nothing here is a
 * column: nobody queries them in SQL.
 */
@Entity
@Table(name = "assistants")
public class Joi extends ExtendableEntity implements PersonaAttributes {

    @ExtendedAttribute
    @Transient
    private String assistantName;

    @ExtendedAttribute
    @Transient
    private String userName;

    /** The wake word, blank for "Hey" and her name. */
    @ExtendedAttribute
    @Transient
    private String wakeWord;

    @ExtendedAttribute
    @Transient
    private String masterTemplate;

    @ExtendedAttribute
    @Transient
    private String summaryPrompt;

    @ExtendedAttribute
    @Transient
    private String daySummaryPrompt;

    @ExtendedAttribute
    @Transient
    private String factsPrompt;

    /** The request for a body's self-image (a multimodal model describes it from snapshots). */
    @ExtendedAttribute
    @Transient
    private String selfImagePrompt;

    /** The request for one toggle of a model, described from two close-ups. */
    @ExtendedAttribute
    @Transient
    private String partImagePrompt;

    /** The request for an outfit from the renders of the model in it ({@code OutfitImageTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String outfitImagePrompt;

    /** Her profiles (home, work: the body she is in and the state of its parts there, the nodes in each), JSON ({@code Profiles}); null for none. */
    @ExtendedAttribute
    @Transient
    private String profiles;

    /** The section of her system prompt about the body she is in ({@code {{#body}}}). */
    @ExtendedAttribute
    @Transient
    private String bodyPrompt;

    /** The state of her body now (outfit, look, parts, stance), added to the newest message only ({@code BodyTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String bodyState;

    /** What she is told when she first wakes up on a node ({@code NodeEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String firstBootEvent;

    /** What she is told when the user comes back to her on a node ({@code NodeEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String connectedEvent;

    /** What she is told when the user moves her onto a Looking Glass ({@code NodeEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String lookingGlassEnteredEvent;

    /** What she is told when the user moves her off the Looking Glass, back into the node's window ({@code NodeEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String lookingGlassExitedEvent;

    /** What she is told when the server was down and is back ({@code NodeEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String serverRestartedEvent;

    /** The line before each message of the user and each event: when it was said ({@code MessageStampTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String messageStamp;

    /** The memories that fit the message, added to it ({@code RecalledMemoriesTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String recalledMemories;

    /** How a description of an image is put into a message when the chat model cannot see ({@code ImageNoteTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String imageNote;

    /** What she is told with the pictures of her tools' results ({@code ToolImagesTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String toolImages;

    /** The request to a model that can see, to describe an image for one that cannot ({@code ImageDescriptionTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String imageDescriptionPrompt;

    /** What she is told when the user asks to change parts of her body and her personality lets her decide ({@code PartRequestTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String partRequestEvent;

    /** What she is told about the web in her system prompt when she can search ({@code WebPromptTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String webPrompt;

    /** What the stronger model is told when it searches the web or reads a page for her ({@code WebTaskTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String webTaskPrompt;

    /** What the stronger model is told when it does a task of an extension for her ({@code ExtensionTaskTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String extensionTaskPrompt;

    /** What she is told when a task of hers ends ({@code TaskEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String taskEvent;

    /** What she is told when an extension reports something ({@code ExtensionEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String extensionEvent;

    @ExtendedAttribute
    @Transient
    private String personality;

    @ExtendedAttribute(inject = true, injectPrefix = "personalities")
    @Transient
    private List<PersonalitySetting> personalities = new ArrayList<>();

    @ExtendedAttribute(inject = true, injectPrefix = "moods")
    @Transient
    private List<MoodSetting> moods = new ArrayList<>();

    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long chatModel;

    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long reasoningModel;

    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long auxiliaryModel;

    @ExtendedAttribute
    @Transient
    private String ttsModel;

    @ExtendedAttribute
    @Transient
    private String voiceActor;

    @ExtendedAttribute
    @Transient
    private String dayBoundary;

    @ExtendedAttribute
    @Transient
    private Integer pauseMinutes;

    /** The AI that writes summaries (marked Summary), null for none: the small-jobs model is used then, see {@code SummaryModels}. */
    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long summaryModel;

    /** What privacy mode uses in place of the chat model: a model marked private, null for the next link (see {@code PrivacyService.privateRole}). */
    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long privateChatModel;

    /** What privacy mode uses in place of the deep reasoning model: a model marked private, null for the next link (see {@code PrivacyService.privateRole}). */
    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long privateReasoningModel;

    /** What privacy mode uses in place of the auxiliary model: a model marked private, null for the next link (see {@code PrivacyService.privateRole}). */
    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long privateAuxiliaryModel;

    /** What privacy mode uses in place of the summary model: a model marked private, null for the next link (see {@code PrivacyService.privateRole}). */
    @ExtendedAttribute
    @Transient
    @CleanupReference(value = Policy.WEAK, target = AI.class)
    private Long privateSummaryModel;

    /** Whether she summarizes the oldest messages on her own when the unsummarized ones pass {@link #autoSummaryPercent}; null for the next link. */
    @ExtendedAttribute
    @Transient
    private Boolean autoSummary;

    /**
     * The share of her chat model's context (percent) the unsummarized messages may take before she summarizes the oldest of
     * them (at most {@link #historySummaryPercent}); null for the next link.
     */
    @ExtendedAttribute
    @Transient
    private Integer autoSummaryPercent;

    /**
     * The share of her chat model's context (percent) past which the oldest unsummarized messages are always summarized, whether she
     * summarizes on her own or not (at most {@code JoiDefaults.HISTORY_SUMMARY_MAX_PERCENT}); null for the next link.
     */
    @ExtendedAttribute
    @Transient
    private Integer historySummaryPercent;

    /** When the summary of the past week may be made on the first day of the next one ({@code HH:mm}), blank for the next link. */
    @ExtendedAttribute
    @Transient
    private String weeklySummaryTime;

    /** When the summary of the past month may be made on the first day of the next one ({@code HH:mm}), blank for the next link. */
    @ExtendedAttribute
    @Transient
    private String monthlySummaryTime;

    /** When the summary of the past year may be made on the first day of the next one ({@code HH:mm}), blank for the next link. */
    @ExtendedAttribute
    @Transient
    private String yearlySummaryTime;

    /** Rolls the summaries of a week up into the week summary ({@code PeriodSummaryTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String weekSummaryPrompt;

    /** Rolls the summaries of a month up into the month summary ({@code PeriodSummaryTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String monthSummaryPrompt;

    /** Rolls the summaries of a year up into the year summary ({@code PeriodSummaryTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String yearSummaryPrompt;

    /** What she is told when a summary was made ({@code SummaryEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String summaryEvent;

    /** What her system prompt says while privacy mode is on ({@code PrivacyTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String privacyPrompt;

    /** The note that privacy mode was turned on, in place of the private messages for an external model ({@code PrivacyTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String privacyEntered;

    /** The note that privacy mode was turned off, after the private messages left out for an external model ({@code PrivacyTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String privacyLeft;

    /** The note before the next message after a reply of hers that a device may not have received whole ({@code DeliveryLostTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String deliveryLostNote;

    /** Her alerts, JSON ({@code domain/alerts/Alerts}: a list of {@code Alert}); null for none. */
    @ExtendedAttribute
    @Transient
    private String alerts;

    /** What she is told when an alert of hers goes off ({@code AlertEventTemplateData}). */
    @ExtendedAttribute
    @Transient
    private String alertEvent;

    /** The animations she plays in her states, JSON ({@code AnimationRoles}); null for none chosen. */
    @ExtendedAttribute
    @Transient
    private String animationRoles;

    /**
     * The uuid of the animation she holds now, her stance ({@code set_stance}): looped by her nodes in place of idle and
     * talking until she ends it; null for none. Kept across turns, reconnects and restarts.
     */
    @ExtendedAttribute
    @Transient
    private String stance;

    /** Why she took her stance, in her words; null for none or not said. */
    @ExtendedAttribute
    @Transient
    private String stanceReason;

    /** When she took her stance, null for none. */
    @ExtendedAttribute
    @Transient
    private Date stanceSince;

    /** The stances she held lately, JSON ({@code StanceLog}); null for none. */
    @ExtendedAttribute
    @Transient
    private String stanceLog;

    /** The key of today's mood, null before the first roll. */
    @ExtendedAttribute
    @Transient
    private String mood;

    /** When the mood was rolled or set, null before the first roll. */
    @ExtendedAttribute
    @Transient
    private Date moodSince;

    /**
     * Since when privacy mode is on (see {@code DESIGN.md} → Privacy mode), null while it is off: what is said meanwhile is private, her
     * turns run on a private model, and her memories are private. Switched by {@code PrivacyService}.
     */
    @ExtendedAttribute
    @Transient
    private Date privacySince;

    @Override
    public String getAssistantName() {
        return assistantName;
    }

    @Override
    public void setAssistantName(String assistantName) {
        this.assistantName = assistantName;
    }

    @Override
    public String getUserName() {
        return userName;
    }

    @Override
    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getWakeWord() {
        return wakeWord;
    }

    public void setWakeWord(String wakeWord) {
        this.wakeWord = wakeWord;
    }

    @Override
    public String getMasterTemplate() {
        return masterTemplate;
    }

    @Override
    public void setMasterTemplate(String masterTemplate) {
        this.masterTemplate = masterTemplate;
    }

    @Override
    public String getSummaryPrompt() {
        return summaryPrompt;
    }

    @Override
    public void setSummaryPrompt(String summaryPrompt) {
        this.summaryPrompt = summaryPrompt;
    }

    @Override
    public String getDaySummaryPrompt() {
        return daySummaryPrompt;
    }

    @Override
    public void setDaySummaryPrompt(String daySummaryPrompt) {
        this.daySummaryPrompt = daySummaryPrompt;
    }

    @Override
    public String getFactsPrompt() {
        return factsPrompt;
    }

    @Override
    public void setFactsPrompt(String factsPrompt) {
        this.factsPrompt = factsPrompt;
    }

    @Override
    public String getSelfImagePrompt() {
        return selfImagePrompt;
    }

    @Override
    public void setSelfImagePrompt(String selfImagePrompt) {
        this.selfImagePrompt = selfImagePrompt;
    }

    @Override
    public String getOutfitImagePrompt() {
        return outfitImagePrompt;
    }

    @Override
    public void setOutfitImagePrompt(String outfitImagePrompt) {
        this.outfitImagePrompt = outfitImagePrompt;
    }

    @Override
    public String getPartImagePrompt() {
        return partImagePrompt;
    }

    @Override
    public void setPartImagePrompt(String partImagePrompt) {
        this.partImagePrompt = partImagePrompt;
    }

    @Override
    public String getBodyPrompt() {
        return bodyPrompt;
    }

    @Override
    public void setBodyPrompt(String bodyPrompt) {
        this.bodyPrompt = bodyPrompt;
    }

    @Override
    public String getBodyState() {
        return bodyState;
    }

    @Override
    public void setBodyState(String bodyState) {
        this.bodyState = bodyState;
    }

    @Override
    public String getPersonality() {
        return personality;
    }

    @Override
    public void setPersonality(String personality) {
        this.personality = personality;
    }

    @Override
    public List<PersonalitySetting> getPersonalities() {
        if (personalities == null) {
            personalities = new ArrayList<>();
        }
        return personalities;
    }

    @Override
    public void setPersonalities(List<PersonalitySetting> personalities) {
        this.personalities = personalities == null ? new ArrayList<>() : new ArrayList<>(personalities);
    }

    @Override
    public List<MoodSetting> getMoods() {
        if (moods == null) {
            moods = new ArrayList<>();
        }
        return moods;
    }

    @Override
    public void setMoods(List<MoodSetting> moods) {
        this.moods = moods == null ? new ArrayList<>() : new ArrayList<>(moods);
    }

    @Override
    public Long getChatModel() {
        return chatModel;
    }

    @Override
    public void setChatModel(Long chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public Long getReasoningModel() {
        return reasoningModel;
    }

    @Override
    public void setReasoningModel(Long reasoningModel) {
        this.reasoningModel = reasoningModel;
    }

    @Override
    public Long getAuxiliaryModel() {
        return auxiliaryModel;
    }

    @Override
    public void setAuxiliaryModel(Long auxiliaryModel) {
        this.auxiliaryModel = auxiliaryModel;
    }

    @Override
    public String getTtsModel() {
        return ttsModel;
    }

    @Override
    public void setTtsModel(String ttsModel) {
        this.ttsModel = ttsModel;
    }

    @Override
    public String getVoiceActor() {
        return voiceActor;
    }

    @Override
    public void setVoiceActor(String voiceActor) {
        this.voiceActor = voiceActor;
    }

    @Override
    public String getDayBoundary() {
        return dayBoundary;
    }

    @Override
    public void setDayBoundary(String dayBoundary) {
        this.dayBoundary = dayBoundary;
    }

    @Override
    public Integer getPauseMinutes() {
        return pauseMinutes;
    }

    @Override
    public void setPauseMinutes(Integer pauseMinutes) {
        this.pauseMinutes = pauseMinutes;
    }

    @Override
    public Long getPrivateChatModel() {
        return privateChatModel;
    }

    @Override
    public void setPrivateChatModel(Long privateChatModel) {
        this.privateChatModel = privateChatModel;
    }

    @Override
    public Long getPrivateReasoningModel() {
        return privateReasoningModel;
    }

    @Override
    public void setPrivateReasoningModel(Long privateReasoningModel) {
        this.privateReasoningModel = privateReasoningModel;
    }

    @Override
    public Long getPrivateAuxiliaryModel() {
        return privateAuxiliaryModel;
    }

    @Override
    public void setPrivateAuxiliaryModel(Long privateAuxiliaryModel) {
        this.privateAuxiliaryModel = privateAuxiliaryModel;
    }

    @Override
    public Long getPrivateSummaryModel() {
        return privateSummaryModel;
    }

    @Override
    public void setPrivateSummaryModel(Long privateSummaryModel) {
        this.privateSummaryModel = privateSummaryModel;
    }

    @Override
    public Long getSummaryModel() {
        return summaryModel;
    }

    @Override
    public void setSummaryModel(Long summaryModel) {
        this.summaryModel = summaryModel;
    }

    @Override
    public Boolean getAutoSummary() {
        return autoSummary;
    }

    @Override
    public void setAutoSummary(Boolean autoSummary) {
        this.autoSummary = autoSummary;
    }

    @Override
    public Integer getHistorySummaryPercent() {
        return historySummaryPercent;
    }

    @Override
    public void setHistorySummaryPercent(Integer historySummaryPercent) {
        this.historySummaryPercent = historySummaryPercent;
    }

    @Override
    public Integer getAutoSummaryPercent() {
        return autoSummaryPercent;
    }

    @Override
    public void setAutoSummaryPercent(Integer autoSummaryPercent) {
        this.autoSummaryPercent = autoSummaryPercent;
    }

    @Override
    public String getWeeklySummaryTime() {
        return weeklySummaryTime;
    }

    @Override
    public void setWeeklySummaryTime(String weeklySummaryTime) {
        this.weeklySummaryTime = weeklySummaryTime;
    }

    @Override
    public String getMonthlySummaryTime() {
        return monthlySummaryTime;
    }

    @Override
    public void setMonthlySummaryTime(String monthlySummaryTime) {
        this.monthlySummaryTime = monthlySummaryTime;
    }

    @Override
    public String getYearlySummaryTime() {
        return yearlySummaryTime;
    }

    @Override
    public void setYearlySummaryTime(String yearlySummaryTime) {
        this.yearlySummaryTime = yearlySummaryTime;
    }

    @Override
    public String getWeekSummaryPrompt() {
        return weekSummaryPrompt;
    }

    @Override
    public void setWeekSummaryPrompt(String weekSummaryPrompt) {
        this.weekSummaryPrompt = weekSummaryPrompt;
    }

    @Override
    public String getMonthSummaryPrompt() {
        return monthSummaryPrompt;
    }

    @Override
    public void setMonthSummaryPrompt(String monthSummaryPrompt) {
        this.monthSummaryPrompt = monthSummaryPrompt;
    }

    @Override
    public String getYearSummaryPrompt() {
        return yearSummaryPrompt;
    }

    @Override
    public void setYearSummaryPrompt(String yearSummaryPrompt) {
        this.yearSummaryPrompt = yearSummaryPrompt;
    }

    @Override
    public String getSummaryEvent() {
        return summaryEvent;
    }

    @Override
    public void setSummaryEvent(String summaryEvent) {
        this.summaryEvent = summaryEvent;
    }

    @Override
    public String getPrivacyPrompt() {
        return privacyPrompt;
    }

    @Override
    public void setPrivacyPrompt(String privacyPrompt) {
        this.privacyPrompt = privacyPrompt;
    }

    @Override
    public String getPrivacyEntered() {
        return privacyEntered;
    }

    @Override
    public void setPrivacyEntered(String privacyEntered) {
        this.privacyEntered = privacyEntered;
    }

    @Override
    public String getPrivacyLeft() {
        return privacyLeft;
    }

    @Override
    public void setPrivacyLeft(String privacyLeft) {
        this.privacyLeft = privacyLeft;
    }

    public String getDeliveryLostNote() {
        return deliveryLostNote;
    }

    public void setDeliveryLostNote(String deliveryLostNote) {
        this.deliveryLostNote = deliveryLostNote;
    }

    public String getProfiles() {
        return profiles;
    }

    public void setProfiles(String profiles) {
        this.profiles = profiles;
    }

    /** Her profiles, as stored. */
    public com.github.enerccio.joi.domain.bodies.Profiles profileSet() {
        return com.github.enerccio.joi.domain.bodies.Profiles.fromJson(profiles);
    }

    public void setProfileSet(com.github.enerccio.joi.domain.bodies.Profiles set) {
        this.profiles = set == null ? null : set.toJson();
    }

    public String getMood() {
        return mood;
    }

    public void setMood(String mood) {
        this.mood = mood;
    }

    public Date getMoodSince() {
        return moodSince;
    }

    public void setMoodSince(Date moodSince) {
        this.moodSince = moodSince;
    }

    public Date getPrivacySince() {
        return privacySince;
    }

    public void setPrivacySince(Date privacySince) {
        this.privacySince = privacySince;
    }

    /** Whether privacy mode is on. */
    public boolean isPrivacyMode() {
        return privacySince != null;
    }

    public String getStanceReason() {
        return stanceReason;
    }

    public void setStanceReason(String stanceReason) {
        this.stanceReason = stanceReason;
    }

    public Date getStanceSince() {
        return stanceSince;
    }

    public void setStanceSince(Date stanceSince) {
        this.stanceSince = stanceSince;
    }

    public String getStanceLog() {
        return stanceLog;
    }

    public void setStanceLog(String stanceLog) {
        this.stanceLog = stanceLog;
    }

    /** The stances she held lately, the last first. */
    public com.github.enerccio.joi.domain.animations.StanceLog stanceLedger() {
        return com.github.enerccio.joi.domain.animations.StanceLog.fromJson(stanceLog);
    }

    public String getStance() {
        return stance;
    }

    public void setStance(String stance) {
        this.stance = stance;
    }

    public String getAnimationRoles() {
        return animationRoles;
    }

    public void setAnimationRoles(String animationRoles) {
        this.animationRoles = animationRoles;
    }

    /** The animations she plays in her states. */
    public AnimationRoles animationRoleSet() {
        return AnimationRoles.fromJson(animationRoles);
    }

    public void setAnimationRoleSet(AnimationRoles roles) {
        this.animationRoles = AnimationRoles.toJson(roles);
    }

    @Override
    public String getFirstBootEvent() {
        return firstBootEvent;
    }

    @Override
    public void setFirstBootEvent(String firstBootEvent) {
        this.firstBootEvent = firstBootEvent;
    }

    @Override
    public String getConnectedEvent() {
        return connectedEvent;
    }

    @Override
    public void setConnectedEvent(String connectedEvent) {
        this.connectedEvent = connectedEvent;
    }

    @Override
    public String getLookingGlassEnteredEvent() {
        return lookingGlassEnteredEvent;
    }

    @Override
    public void setLookingGlassEnteredEvent(String lookingGlassEnteredEvent) {
        this.lookingGlassEnteredEvent = lookingGlassEnteredEvent;
    }

    @Override
    public String getLookingGlassExitedEvent() {
        return lookingGlassExitedEvent;
    }

    @Override
    public void setLookingGlassExitedEvent(String lookingGlassExitedEvent) {
        this.lookingGlassExitedEvent = lookingGlassExitedEvent;
    }

    @Override
    public String getMessageStamp() {
        return messageStamp;
    }

    public void setMessageStamp(String messageStamp) {
        this.messageStamp = messageStamp;
    }

    public String getRecalledMemories() {
        return recalledMemories;
    }

    public void setRecalledMemories(String recalledMemories) {
        this.recalledMemories = recalledMemories;
    }

    public String getImageNote() {
        return imageNote;
    }

    public void setImageNote(String imageNote) {
        this.imageNote = imageNote;
    }

    public String getToolImages() {
        return toolImages;
    }

    public void setToolImages(String toolImages) {
        this.toolImages = toolImages;
    }

    public String getImageDescriptionPrompt() {
        return imageDescriptionPrompt;
    }

    public void setImageDescriptionPrompt(String imageDescriptionPrompt) {
        this.imageDescriptionPrompt = imageDescriptionPrompt;
    }

    public String getServerRestartedEvent() {
        return serverRestartedEvent;
    }

    public void setServerRestartedEvent(String serverRestartedEvent) {
        this.serverRestartedEvent = serverRestartedEvent;
    }

    public String getPartRequestEvent() {
        return partRequestEvent;
    }

    @Override
    public void setPartRequestEvent(String partRequestEvent) {
        this.partRequestEvent = partRequestEvent;
    }

    @Override
    public String getExtensionTaskPrompt() {
        return extensionTaskPrompt;
    }

    @Override
    public void setExtensionTaskPrompt(String extensionTaskPrompt) {
        this.extensionTaskPrompt = extensionTaskPrompt;
    }

    @Override
    public String getWebPrompt() {
        return webPrompt;
    }

    @Override
    public void setWebPrompt(String webPrompt) {
        this.webPrompt = webPrompt;
    }

    @Override
    public String getWebTaskPrompt() {
        return webTaskPrompt;
    }

    @Override
    public void setWebTaskPrompt(String webTaskPrompt) {
        this.webTaskPrompt = webTaskPrompt;
    }

    @Override
    public String getTaskEvent() {
        return taskEvent;
    }

    @Override
    public void setTaskEvent(String taskEvent) {
        this.taskEvent = taskEvent;
    }

    public String getAlerts() {
        return alerts;
    }

    public void setAlerts(String alerts) {
        this.alerts = alerts;
    }

    @Override
    public String getAlertEvent() {
        return alertEvent;
    }

    @Override
    public void setAlertEvent(String alertEvent) {
        this.alertEvent = alertEvent;
    }

    @Override
    public String getExtensionEvent() {
        return extensionEvent;
    }

    @Override
    public void setExtensionEvent(String extensionEvent) {
        this.extensionEvent = extensionEvent;
    }
}
