package com.github.enerccio.joi.domain.collections;

/**
 * What a {@code WebResult} holds. Stored by name, so the names never change.
 */
public enum WebResultKind {

    /** The results of one search (title, address, snippet). */
    SEARCH,
    /** The text of one page. */
    PAGE,
    /** What a task of the stronger model found (its answer with the sources). */
    TASK
}
