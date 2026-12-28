package com.github.enerccio.joi.domain.model.impl;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.*;

/**
 * What one search, page or task of hers brought back from the web, kept so the same search or page is not fetched again while it is
 * fresh, and so she can read it again when her history shows only a note of it (her reference is {@code r<id>}, see
 * {@code WebResults}). A table of its own: it is looked up by assistant, kind, key and time.
 */
@Entity
@Table(name = "web_results")
public class WebResult extends ExtendableEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "joi_id", nullable = false)
    @CleanupReference(Policy.OWNED_BY)
    private Joi joi;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WebResultKind kind;

    /** What it is found by while fresh: a hash of the source and the words of a search, or of the address of a page; null for a task. */
    @Column(name = "cache_key", length = 64)
    private String cacheKey;

    /** What it was: the words of the search, the address of the page, the title of the task. */
    @ExtendedAttribute
    @Transient
    private String label;

    /** The text she was given (marked as data from the web). */
    @ExtendedAttribute
    @Transient
    private String content;

    public Joi getJoi() {
        return joi;
    }

    public void setJoi(Joi joi) {
        this.joi = joi;
    }

    public WebResultKind getKind() {
        return kind;
    }

    public void setKind(WebResultKind kind) {
        this.kind = kind;
    }

    public String getCacheKey() {
        return cacheKey;
    }

    public void setCacheKey(String cacheKey) {
        this.cacheKey = cacheKey;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
