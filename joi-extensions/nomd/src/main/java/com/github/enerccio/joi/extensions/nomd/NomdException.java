package com.github.enerccio.joi.extensions.nomd;

/** A call of nomd's API that failed; the message is for the model and the user (never the key). */
public class NomdException extends Exception {

    private final int status;

    public NomdException(int status, String message) {
        super(message);
        this.status = status;
    }

    public NomdException(String message, Throwable cause) {
        super(message, cause);
        this.status = 0;
    }

    /** The HTTP status, 0 when there was no answer. */
    public int status() {
        return status;
    }
}
