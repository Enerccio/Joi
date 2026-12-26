package com.github.enerccio.joi.domain.service;

import com.github.enerccio.joi.domain.settings.JoiAppSettings;

/**
 * The administrator's settings of the installation, in the application's settings: one object that holds the core's part
 * ({@link JoiAppSettings}) and what the application on the core adds, each a record of its own with names of its own.
 */
public interface JoiAppSettingsService {

    /** The core's part of what is stored, {@link JoiAppSettings#DEFAULT} when nothing is. */
    JoiAppSettings get() throws Exception;

    /** Stores the core's part; administrators only. */
    void save(JoiAppSettings settings) throws Exception;

    /** A part of what is stored: the values the record names (0 or false for one that is not stored), the fallback when nothing is stored. */
    <T extends Record> T part(Class<T> type, T fallback) throws Exception;

    /** Stores the values the record names and leaves the others as they are; administrators only. */
    void savePart(Record part) throws Exception;

    /**
     * Whether the current user may have the server call servers of theirs on its own network: an administrator always,
     * another user when {@link JoiAppSettings#usersMayUseLocalServers()} is on.
     */
    boolean localServersAllowed() throws Exception;
}
