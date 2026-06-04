package com.svenruppert.mcp.ui;

import com.svenruppert.dependencies.core.net.HttpStatus;

/**
 * Small utility helpers around {@link HttpStatus} that tolerate non-standard
 * codes encountered when talking to external servers (Ollama, proxies). The
 * standard {@link HttpStatus#fromCode(int)} throws on unknown codes; the
 * methods here downgrade an unknown code to a non-successful result instead
 * of propagating an exception.
 */
final class HttpStatuses {

    private HttpStatuses() {
    }

    static boolean isSuccessful(int statusCode) {
        try {
            return HttpStatus.fromCode(statusCode).isSuccessful();
        } catch (IllegalArgumentException unknown) {
            return false;
        }
    }
}
