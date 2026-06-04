package com.svenruppert.mcp.mcp;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;

public final class JsonRpc {

    public static final String VERSION = "2.0";

    public static final int PARSE_ERROR     = -32700;
    public static final int INVALID_REQUEST = -32600;
    public static final int METHOD_NOT_FOUND = -32601;
    public static final int INVALID_PARAMS  = -32602;
    public static final int INTERNAL_ERROR  = -32603;

    private JsonRpc() {
    }

    public sealed interface Response permits Success, Error {
        JsonNode id();
        default String jsonrpc() { return VERSION; }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Success(String jsonrpc, JsonNode id, JsonNode result) implements Response {
        public static Success of(JsonNode id, JsonNode result) {
            return new Success(VERSION, id == null ? NullNode.instance : id, result);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Error(String jsonrpc, JsonNode id, ErrorBody error) implements Response {
        public static Error of(JsonNode id, int code, String message) {
            return new Error(VERSION, id == null ? NullNode.instance : id,
                    new ErrorBody(code, message, null));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorBody(int code, String message, JsonNode data) {}
}
