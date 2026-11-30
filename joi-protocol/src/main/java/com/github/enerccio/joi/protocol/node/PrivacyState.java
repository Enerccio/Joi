package com.github.enerccio.joi.protocol.node;

/**
 * {@code privacy} (since 1.19): privacy mode of the assistant, both ways. The server sends it after a node's manifest and each time the
 * mode changes, to every node of hers; a node sends it to turn the mode on or off (answered by {@code error} {@code conflict} when the user
 * has no private chat model).
 *
 * @param on    whether privacy mode is on (from the server), or is to be (from a node)
 * @param since when it was turned on, ISO 8601, null while it is off; set by the server only
 */
public record PrivacyState(boolean on, String since) {
}
