package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Whether an Endpoint can be used without signing in, and which rule says so. */
record Exposure(Level level, String reason) {
    /** Most exposed first. */
    enum Level {
        @JsonProperty("Public") PUBLIC,
        @JsonProperty("Unknown") UNKNOWN,
        @JsonProperty("Protected") PROTECTED
    }

    static Exposure unknown(String reason) {
        return new Exposure(Level.UNKNOWN, reason);
    }
}
