package com.github.enerccio.joi.domain.settings;

import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;

/**
 * What the administrator decides of the assistants' files for the whole installation (Administration → App settings), kept in the object
 * of the core's {@link JoiAppSettings}.
 *
 * @param workspaceMaxFileBytes   the largest text file in the workspace of an assistant; zero or less: the platform's default
 * @param workspaceMaxTotalBytes  what all the files of one workspace add up to at most; zero or less: the default
 * @param workspaceMaxFiles       the most files in one workspace (folders are free); zero or less: the default
 * @param workspaceMaxImageBytes  the largest image file; zero or less: the default
 * @param workspaceMaxArchiveBytes the largest zip file; zero or less: the default
 * @param fileOfferHours          how long a file she offers to the user ({@code offer_file}) can be downloaded, in hours; zero
 *                                or less: {@link #FILE_OFFER_HOURS}
 */
public record AssistantAppSettings(long workspaceMaxFileBytes, long workspaceMaxTotalBytes, int workspaceMaxFiles, long workspaceMaxImageBytes,
                                   long workspaceMaxArchiveBytes, int fileOfferHours) {

    /** How long an offered file can be downloaded when the administrator did not say, in hours. */
    public static final int FILE_OFFER_HOURS = 24;

    /** The workspaces have the default limits, an offered file its default time. */
    public static final AssistantAppSettings DEFAULT = new AssistantAppSettings(0, 0, 0, 0, 0, 0);

    /** How long an offered file can be downloaded, in hours: what is set, else the default. */
    public int fileOfferHoursOrDefault() {
        return fileOfferHours > 0 ? fileOfferHours : FILE_OFFER_HOURS;
    }

    /** The same settings with other limits of a workspace. */
    public AssistantAppSettings withWorkspaceLimits(WorkspaceLimits limits) {
        return new AssistantAppSettings(limits.maxFileBytes(), limits.maxTotalBytes(), limits.maxFiles(), limits.maxImageBytes(),
                limits.maxArchiveBytes(), fileOfferHours);
    }

    /** What the workspace of one assistant may hold: what is set, the platform's default for what is not. */
    public WorkspaceLimits workspaceLimits() {
        WorkspaceLimits standard = WorkspaceLimits.DEFAULT;
        return new WorkspaceLimits(workspaceMaxFileBytes > 0 ? workspaceMaxFileBytes : standard.maxFileBytes(),
                workspaceMaxTotalBytes > 0 ? workspaceMaxTotalBytes : standard.maxTotalBytes(),
                workspaceMaxFiles > 0 ? workspaceMaxFiles : standard.maxFiles(),
                workspaceMaxImageBytes > 0 ? workspaceMaxImageBytes : standard.maxImageBytes(),
                workspaceMaxArchiveBytes > 0 ? workspaceMaxArchiveBytes : standard.maxArchiveBytes());
    }
}
