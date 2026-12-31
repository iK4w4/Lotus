package io.github.ik4w4.lotus.core.util;

/**
 * Pure formatting for the branded server announcement behind
 * {@code /lotus broadcast <message>} and
 * {@code LotusCoreApi.broadcast(String)}: deploy/restart warnings
 * without the vanilla {@code [Server]} / {@code [Rcon]} prefix that
 * {@code /say} adds. The result carries '&amp;' codes; colourise with
 * {@link Text#color(String)} before sending. '&amp;' codes inside the
 * message itself are honoured the same way.
 */
public final class BrandedBroadcast {

    /** Brand prefix, '&amp;' codes included, message appended after it. */
    public static final String PREFIX = "&d&l\u2726 LOTUS \u2726 &f";

    private BrandedBroadcast() { }

    /**
     * Branded line for {@code message} (trimmed), or null when the
     * message is null/blank - the caller then shows usage instead of
     * broadcasting an empty brand line.
     */
    public static String format(String message) {
        if (message == null) {
            return null;
        }
        String trimmed = message.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return PREFIX + trimmed;
    }
}
