package com.github.enerccio.joi.api;

/**
 * Calls that need no credentials of Joi's API: a bean of this type answers every call below {@code /api/v1/<root>/}, before the caller is
 * looked at, and checks it itself. Nobody is logged in while it runs. Found by its type at each call ({@link JoiApiRoutes}).
 */
public interface JoiApiOpenRoute {

    /** The first segment of its paths, which no other route has (the server does not start). */
    String root();

    /** @param path the path after {@code /api/v1/<root>/} */
    void handle(ApiCall call, String path, ApiSink sink) throws Exception;
}
