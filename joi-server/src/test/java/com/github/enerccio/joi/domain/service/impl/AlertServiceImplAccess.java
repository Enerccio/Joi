package com.github.enerccio.joi.domain.service.impl;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.gson.JsonParser;

/** The package-private parts of {@link AlertServiceImpl} for the tests of other packages. */
public final class AlertServiceImplAccess {

    private AlertServiceImplAccess() {
    }

    public static String check(ObjectNode schema, String arguments) {
        return AlertServiceImpl.checkArguments(schema, JsonParser.parseString(arguments).getAsJsonObject());
    }
}
