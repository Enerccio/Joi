package com.github.enerccio.joi.domain.convert;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * The conversions of the converter page ({@code ui/convert/ConverterView}): anybody who reaches its port converts an avatar to a
 * {@code .joim}, without an account. Everything is in a temporary folder per upload and in memory, nothing in the database.
 */
public interface ConverterService {

    /** The port the page answers on, 0 when the page is off. */
    int getPort();

    /** The largest upload, in bytes. */
    long getMaxUpload();

    /** The minutes without activity after which an upload is deleted. */
    int getIdleMinutes();

    /**
     * Takes an upload.
     *
     * @param content read to its end, as far as it is not too large
     * @throws ConverterException when it is refused; nothing of it is kept
     */
    ConverterWorkspace upload(String fileName, InputStream content) throws ConverterException, IOException;

    /** The upload with the id, null when there is none (any more). */
    ConverterWorkspace find(String id);

    /** Converts it with its settings, after the conversions that wait and after those of the users of Joi. */
    void convert(ConverterWorkspace workspace) throws ConverterException;

    /** How many conversions are before it, 0 when it is the next or does not wait. */
    int ahead(ConverterWorkspace workspace);

    /**
     * Writes what is needed to find out why a conversion failed, as a zip: the settings, the whole log, the report, the Unity materials
     * and the names of the files. Nothing of the avatar itself.
     */
    File writeReport(ConverterWorkspace workspace) throws IOException;

    /** Deletes it now, a conversion that runs is ended. */
    void delete(ConverterWorkspace workspace);
}
