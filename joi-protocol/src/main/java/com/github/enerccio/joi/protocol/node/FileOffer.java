package com.github.enerccio.joi.protocol.node;

/**
 * The arguments of the node tool {@value #TOOL} (since 1.22): a file of her workspace she offers to the user. The node shows the offer;
 * when the user takes it, it downloads the file with its own credentials from {@link #path()} ({@code GET /api/v1/jois/{id}/offers/{offer}})
 * and saves it where the user chooses. The bytes never pass through the tool call.
 *
 * @param offer     the offer's id
 * @param name      the file's name, without folders
 * @param size      its size in bytes when it was offered
 * @param mimeType  what it is, guessed from its name; null when not known
 * @param path      where to download it, relative to the server's address
 * @param expiresAt until when it can be downloaded (ISO-8601)
 * @param note      what she says the file is; null for nothing
 */
public record FileOffer(String offer, String name, long size, String mimeType, String path, String expiresAt, String note) {

    /** The tool's name in a node's manifest. */
    public static final String TOOL = "offer_file";
}
