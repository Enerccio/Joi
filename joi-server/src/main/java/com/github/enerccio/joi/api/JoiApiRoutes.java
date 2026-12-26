package com.github.enerccio.joi.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The routes of Joi's API, the core's and the application's: of every bean that is a {@link JoiApiRoute} or a {@link JoiApiOpenRoute}. */
public class JoiApiRoutes implements SmartInitializingSingleton {

    @Autowired
    private ObjectProvider<JoiApiRoute> routes;

    @Autowired
    private ObjectProvider<JoiApiOpenRoute> open;

    /** One call with two routes would be answered by the one that happens to be asked first: the server does not start with them. */
    @Override
    public void afterSingletonsInstantiated() {
        record Owned(JoiApiRoute.Endpoint endpoint, String owner) {
        }
        List<Owned> seen = new ArrayList<>();
        Set<String> roots = new HashSet<>();
        roots.add(JoiAdminApi.ROOT);
        for (JoiApiRoute route : routes.stream().toList()) {
            String owner = route.getClass().getName();
            for (JoiApiRoute.Endpoint endpoint : route.endpoints()) {
                if (endpoint.root().equals("*") || endpoint.root().equals(JoiAdminApi.ROOT)) {
                    throw new IllegalStateException("A route of the API cannot be " + endpoint.method() + " " + endpoint.path() + ": " + owner);
                }
                for (Owned other : seen) {
                    if (endpoint.overlaps(other.endpoint())) {
                        throw new IllegalStateException("Two routes of the API answer " + endpoint.method() + " " + endpoint.path() + ": "
                                + other.owner() + " (" + other.endpoint().path() + ") and " + owner);
                    }
                }
                seen.add(new Owned(endpoint, owner));
                roots.add(endpoint.root());
            }
        }
        for (JoiApiOpenRoute route : open.stream().toList()) {
            if (!roots.add(route.root())) {
                throw new IllegalStateException("The calls without credentials below " + route.root() + " have another route: " + route.getClass().getName());
            }
        }
    }

    /** What answers the call of a user, null for nothing. */
    JoiApiRoute.Handler find(String method, List<String> path) {
        return routes.stream().flatMap(route -> route.endpoints().stream()).filter(endpoint -> endpoint.matches(method, path))
                .map(JoiApiRoute.Endpoint::handler).findFirst().orElse(null);
    }

    /** What answers the calls below that first segment without credentials, null for nothing: they need them. */
    JoiApiOpenRoute open(String root) {
        return open.stream().filter(route -> route.root().equals(root)).findFirst().orElse(null);
    }
}
