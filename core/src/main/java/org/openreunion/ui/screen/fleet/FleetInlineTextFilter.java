package org.openreunion.ui.screen.fleet;

import java.util.Objects;

/**
 * Pure input filter for inline fleet/group name editing ({@code New Fleet Group} 14-char limit and {@code Group
 * Composition} 17-char rename limit), accepting ASCII spaces, letters, and digits while overwriting the final slot when
 * full.
 */
public final class FleetInlineTextFilter {
    public static final int MAX_CREATE_LENGTH = 14;
    public static final int MAX_RENAME_LENGTH = 17;

    private FleetInlineTextFilter() {}

    /** Returns whether {@code ch} is accepted inside fleet and local force names ({@code [A-Za-z0-9 ]}). */
    public static boolean isAllowedChar(char ch) {
        return ch == ' ' || (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
    }

    /** Appends {@code ch} to {@code current} if allowed; overwrites the last slot when at {@code maxLength}. */
    public static String appendChar(String current, char ch, int maxLength) {
        Objects.requireNonNull(current, "current");
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive: " + maxLength);
        }
        if (!isAllowedChar(ch)) {
            return current;
        }
        String clamped = sanitise(current, maxLength);
        if (clamped.length() < maxLength) {
            return clamped + ch;
        }
        return clamped.substring(0, maxLength - 1) + ch;
    }

    /** Deletes the final character of {@code current} when non-empty. */
    public static String backspace(String current) {
        Objects.requireNonNull(current, "current");
        if (current.isEmpty()) {
            return "";
        }
        return current.substring(0, current.length() - 1);
    }

    /** Strips disallowed characters and clamps length to {@code maxLength}. */
    public static String sanitise(String raw, int maxLength) {
        Objects.requireNonNull(raw, "raw");
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive: " + maxLength);
        }
        var sb = new StringBuilder(Math.min(raw.length(), maxLength));
        for (int i = 0; i < raw.length() && sb.length() < maxLength; i++) {
            char ch = raw.charAt(i);
            if (isAllowedChar(ch)) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /** Returns the 0-based inline underline cursor X pixel position from {@code inputX} ({@code 6px} glyph advance). */
    public static int cursorX(int inputX, int length, int widthChars) {
        int clampedLen = Math.max(0, length);
        int cursorSlot = clampedLen < widthChars ? clampedLen : Math.max(0, widthChars - 1);
        return inputX + (cursorSlot * 6);
    }
}
