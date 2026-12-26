package com.github.enerccio.joi.api;

import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService.Principal;

import java.util.List;

/**
 * Calls of Joi's API that a bean answers: every bean of this type is asked for its endpoints at each call ({@link JoiApiRoutes}), so
 * {@link JoiApi}, which has the core's own, does not know what the application adds. By then the caller is known and the scope of the key
 * checked (READ for a GET, WRITE for the others), and the handler runs in the request scope of that user: what it reads must still be
 * found as the user's ({@link JoiApi#joi}). What it throws is answered as for every call: a {@link JoiApi.ApiException} as it says, an
 * {@link IllegalArgumentException} with 400, an {@link IllegalStateException} with 409, a {@link SecurityException} with 403.
 */
public interface JoiApiRoute {

    /** Its calls, the same ones each time. */
    List<Endpoint> endpoints();

    /**
     * A call.
     *
     * @param method the method, in capitals
     * @param path   the path after {@code /api/v1/}; a star is any one segment, never the first one. No other endpoint matches the
     *               same call (the server does not start with two)
     */
    record Endpoint(String method, String path, Handler handler) {

        /** Whether the call is this one. */
        boolean matches(String method, List<String> segments) {
            return this.method.equalsIgnoreCase(method) && fits(segments, false);
        }

        /** Whether a call can be both. */
        boolean overlaps(Endpoint other) {
            return method.equalsIgnoreCase(other.method) && fits(other.segments(), true);
        }

        /** The first segment, which is never {@code *}. */
        String root() {
            return segments().getFirst();
        }

        private List<String> segments() {
            return List.of(path.split("/"));
        }

        private boolean fits(List<String> others, boolean patterns) {
            List<String> own = segments();
            if (own.size() != others.size()) {
                return false;
            }
            for (int i = 0; i < own.size(); i++) {
                if (!own.get(i).equals("*") && !own.get(i).equals(others.get(i)) && !(patterns && others.get(i).equals("*"))) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Answers a call. */
    interface Handler {

        /** @param path the segments of the path after {@code /api/v1} */
        void handle(ApiCall call, List<String> path, Principal principal, ApiSink sink) throws Exception;
    }
}
