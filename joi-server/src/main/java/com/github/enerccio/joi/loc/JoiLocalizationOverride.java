package com.github.enerccio.joi.loc;

import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.LocalizationOverride;

/**
 * The platform's texts as Joi shows them: where the English ones say "this application" or "the application", these say
 * Joi, and a few have Joi's own wording. A bean in {@code container-config.xml}, picked up by the platform's localization.
 */
public class JoiLocalizationOverride extends LocalizationOverride {

    public static final String APP = "Joi";

    public JoiLocalizationOverride() {
        // the platform's English texts name no application ("this application", "the application"): Joi's name in their place
        replace("en", "this application", APP);
        replace("en", "the application", APP);
        replace("en", "The application", APP);
        replace("en", "next application start", "next start of " + APP);
        // what Joi logs as jobs (the kinds are in JoiJobs)
        text("en", L.HELP_JOBS_ADMIN, "Every job that talks to an external AI (a chat turn, a summary, a task of an assistant, the description of a model, "
                + "a speech) or converts a model with Blender is logged here with the user, its start and end and each call it made to a model, "
                + "a speech backend or Blender. Only metadata is kept, never the text. Nothing is deleted automatically: set the filter and delete "
                + "the matching jobs.");
        // the platform's text names plugins; Joi has extensions
        text("en", L.HELP_UPDATE, "Updates a Docker installation from its Git checkout without logging in to the server: the newest version of the branch "
                + "is pulled and built, with the extensions, and Joi is restarted.");
    }
}
