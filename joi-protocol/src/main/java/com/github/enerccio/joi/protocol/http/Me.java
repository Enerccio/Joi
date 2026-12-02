package com.github.enerccio.joi.protocol.http;

import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;

import java.util.List;

/**
 * {@code GET /api/v1/me}: whom the call acts for.
 *
 * @param login  the login of the user
 * @param name   their full name, else the login
 * @param method how the call was authenticated
 * @param scopes the scopes the call may use now (since 1.21 the names of the server's scopes, such as {@code READ}, {@code WRITE},
 *               {@code UPDATE}, {@code EXTENSIONS}): those of a token, the device scopes of an OAuth device, the local node and no auth;
 *               null from a server before 1.13
 */
public record Me(String login, String name, AuthMethod method, List<String> scopes) {
}
