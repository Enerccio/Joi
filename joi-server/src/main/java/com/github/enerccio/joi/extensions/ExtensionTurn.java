package com.github.enerccio.joi.extensions;

import java.io.File;
import java.util.Date;
import java.util.List;

/**
 * The turn a {@link ToolProvider} offers functions to (see {@link ToolProvider#withTurn}): whether it is private, and the images the user
 * sent her. Read it in a function's handler, when she calls it, not to change what is offered: the functions' names, descriptions and
 * schemas are the same in every turn, whatever the turn holds, or the model server's cache of the prompt starts over.
 */
public interface ExtensionTurn {

    /** A turn with nothing to tell: not private, no images (a provider asked outside a turn). */
    ExtensionTurn NONE = new ExtensionTurn() {
        @Override
        public boolean privateTurn() {
            return false;
        }

        @Override
        public List<Image> images() {
            return List.of();
        }
    };

    /**
     * An image the user sent.
     *
     * @param number its number, from 1 (the newest), as her {@code list_chat_images} numbers it, so she names it the same to every function
     * @param sentAt when its message was sent; null for the message being answered
     * @param words  what the user wrote with it, may be null
     * @param file   the JPEG as the server keeps it (upright, scaled down); read it, never change or delete it
     */
    record Image(int number, Date sentAt, String words, File file) {
    }

    /**
     * Whether the turn is private: privacy mode on and a private model. What a function reads in a private turn stays private; a tool the user
     * marked private is offered only in such a turn (the chain decides that, not the extension).
     */
    boolean privateTurn();

    /**
     * The images the user sent her, the newest first: those of the message being answered, then those of the messages before, at most 12;
     * none that are gone, and outside a private turn none of a private message. Call it in the function's handler (the request scope of
     * her user).
     */
    List<Image> images() throws Exception;
}
