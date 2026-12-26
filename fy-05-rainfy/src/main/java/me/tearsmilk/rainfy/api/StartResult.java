package me.tearsmilk.rainfy.api;

public enum StartResult {
    OK,
    UNKNOWN_RAIN,
    UNKNOWN_ZONE,
    /** It already rains in this zone. */
    ALREADY,
    /** limits.max-active in config.yml. */
    TOO_MANY,
    /** Another plugin cancelled the event. */
    CANCELLED
}
