package com.github.enerccio.joi.domain.model.impl;

import com.github.enerccio.joi.domain.collections.SummaryType;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import com.github.enerccio.llm.commons.domain.traits.Fulltextable;
import jakarta.persistence.*;

import java.util.Date;

/**
 * A summary of a time of the conversation: {@link #getCoverFrom()} (inclusive) to {@link #getCoverTo()} (exclusive).
 * It covers a time, not a list of messages: a day summary covers the messages sent in its day, a week summary is made
 * from the day summaries of its week (through the week's prompt), and so on (see {@link SummaryType}). A prompt that
 * shows the past takes the longest summary of a time and skips the shorter ones it covers ({@code SummaryCoverage}).
 */
@Entity
@Table(name = "summaries")
public class Summary extends ExtendableEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "joi_id", nullable = false)
    @CleanupReference(Policy.OWNED_BY)
    private Joi joi;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SummaryType summaryType = SummaryType.DAY;

    @Column(nullable = false)
    private Date coverFrom;

    @Column(nullable = false)
    private Date coverTo;

    /**
     * Made of private messages (or of summaries that were): it has a {@link #fullSummary}, and its {@link #summary} leaves them out. The
     * column is older than the two texts; nothing is left out of a roll-up for it any more.
     */
    @Column(nullable = false)
    private boolean privateMode;

    /**
     * Made from messages and still to be rolled into its day: a part of a day (after a pause, when the conversation grew
     * or by hand). The day's summary, the week's and the rest are made from other summaries and are not partial.
     */
    @ExtendedAttribute
    @Transient
    private Boolean partial;

    /** Why it was made: {@code quiet}, {@code auto}, {@code manual} or {@code roll}; null for none. */
    @ExtendedAttribute
    @Transient
    private String origin;

    /** How many messages it was made from, null when it was made from summaries. */
    @ExtendedAttribute
    @Transient
    private Integer messageCount;

    /**
     * The public text: what an external model reads. Of private messages it was written without them, with notes that privacy mode was
     * entered and left in their place; else it is the only text.
     */
    @ExtendedAttribute
    @Fulltextable
    @Transient
    private String summary;

    /**
     * The full text, of every message, the private ones too, written by a private model: what a private model reads. Null when there is
     * nothing private in it (the public text is the whole), or when no private model could write it.
     */
    @ExtendedAttribute
    @Transient
    private String fullSummary;

    /** The model that wrote {@link #fullSummary}. */
    @ExtendedAttribute
    @Transient
    private String fullModelUsed;

    @ExtendedAttribute
    @Transient
    private Long summaryTokens;

    @ExtendedAttribute
    @Transient
    private String reasoning;

    @ExtendedAttribute
    @Transient
    private Long reasoningTokens;

    @ExtendedAttribute
    @Transient
    private String modelUsed;

    public Joi getJoi() {
        return joi;
    }

    public void setJoi(Joi joi) {
        this.joi = joi;
    }

    public SummaryType getSummaryType() {
        return summaryType;
    }

    public void setSummaryType(SummaryType summaryType) {
        this.summaryType = summaryType;
    }

    public Date getCoverFrom() {
        return coverFrom;
    }

    public void setCoverFrom(Date coverFrom) {
        this.coverFrom = coverFrom;
    }

    public Date getCoverTo() {
        return coverTo;
    }

    public void setCoverTo(Date coverTo) {
        this.coverTo = coverTo;
    }

    /** Whether this summary's time holds the whole time of the other one. */
    public boolean covers(Summary other) {
        return !coverFrom.after(other.coverFrom) && !coverTo.before(other.coverTo);
    }

    public boolean isPrivateMode() {
        return privateMode;
    }

    public void setPrivateMode(boolean privateMode) {
        this.privateMode = privateMode;
    }

    public boolean isPartial() {
        return Boolean.TRUE.equals(partial);
    }

    public void setPartial(boolean partial) {
        this.partial = partial ? Boolean.TRUE : null;
    }

    public String getOrigin() {
        return origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    public Integer getMessageCount() {
        return messageCount;
    }

    public void setMessageCount(Integer messageCount) {
        this.messageCount = messageCount;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getFullSummary() {
        return fullSummary;
    }

    public void setFullSummary(String fullSummary) {
        this.fullSummary = fullSummary;
    }

    public String getFullModelUsed() {
        return fullModelUsed;
    }

    public void setFullModelUsed(String fullModelUsed) {
        this.fullModelUsed = fullModelUsed;
    }

    /** The text a model reads: the full one for a private model when there is one, else the public one. */
    public String text(boolean full) {
        return full && fullSummary != null && !fullSummary.isBlank() ? fullSummary : summary;
    }

    public Long getSummaryTokens() {
        return summaryTokens;
    }

    public void setSummaryTokens(Long summaryTokens) {
        this.summaryTokens = summaryTokens;
    }

    public String getReasoning() {
        return reasoning;
    }

    public void setReasoning(String reasoning) {
        this.reasoning = reasoning;
    }

    public Long getReasoningTokens() {
        return reasoningTokens;
    }

    public void setReasoningTokens(Long reasoningTokens) {
        this.reasoningTokens = reasoningTokens;
    }

    public String getModelUsed() {
        return modelUsed;
    }

    public void setModelUsed(String modelUsed) {
        this.modelUsed = modelUsed;
    }
}
