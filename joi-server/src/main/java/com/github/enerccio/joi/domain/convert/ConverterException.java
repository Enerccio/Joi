package com.github.enerccio.joi.domain.convert;

/** The converter page refused an upload or a conversion. */
public class ConverterException extends Exception {

    /** Why. */
    public enum Reason {
        /** The upload is larger than allowed. */
        TOO_LARGE,
        /** Too many uploads are kept, or the disk is full. */
        FULL,
        /** Too many conversions wait. */
        QUEUE_FULL,
        /** It is no model, nor a zip or a package with one. */
        NOT_A_MODEL,
        /** It can't be read to its end. */
        UNREADABLE
    }

    private final Reason reason;

    public ConverterException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
