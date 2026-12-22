package dev.blockagentspaces.team;

/** Turns an age in seconds into the short words used on every sign and screen. */
public final class Freshness {
    private Freshness() { }

    public static String age(long seconds) {
        if (seconds < 5) return "now";
        if (seconds < 60) return seconds + "s";
        if (seconds < 3_600) return seconds / 60 + "m";
        if (seconds < 86_400) return seconds / 3_600 + "h";
        return seconds / 86_400 + "d";
    }

    public static String ago(long seconds) { return seconds < 5 ? "just now" : age(seconds) + " ago"; }
}
