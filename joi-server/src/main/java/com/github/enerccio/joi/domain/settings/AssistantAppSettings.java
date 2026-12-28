package com.github.enerccio.joi.domain.settings;

/**
 * What the administrator decides of the assistants' files for the whole installation (Administration → App settings), kept in the object
 * of the core's {@link JoiAppSettings}, beside the limits of the workspaces ({@link WorkspaceSettings}).
 *
 * @param fileOfferHours how long a file she offers to the user ({@code offer_file}) can be downloaded, in hours; zero or less: {@link #FILE_OFFER_HOURS}
 */
public record AssistantAppSettings(int fileOfferHours) {

    /** How long an offered file can be downloaded when the administrator did not say, in hours. */
    public static final int FILE_OFFER_HOURS = 24;

    /** An offered file has its default time. */
    public static final AssistantAppSettings DEFAULT = new AssistantAppSettings(0);

    /** How long an offered file can be downloaded, in hours: what is set, else the default. */
    public int fileOfferHoursOrDefault() {
        return fileOfferHours > 0 ? fileOfferHours : FILE_OFFER_HOURS;
    }
}
