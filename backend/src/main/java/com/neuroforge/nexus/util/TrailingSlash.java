package com.neuroforge.nexus.util;

/** Removes only trailing ASCII slash characters from configured URL strings. */
public final class TrailingSlash {
    private TrailingSlash() {}

    public static String remove(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }
}
