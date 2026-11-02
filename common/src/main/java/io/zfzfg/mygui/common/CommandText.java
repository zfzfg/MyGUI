package io.zfzfg.mygui.common;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Free-text commands and permission nodes shared by the validator and the server. */
public final class CommandText {
    /** Default click right for a console button set to "everyone with GUI access". */
    public static final String PUBLIC_PERMISSION = "mygui.public";

    private static final Pattern PLACEHOLDER = Pattern.compile("%([A-Za-z0-9_]+)%");
    private static final Pattern PERMISSION = Pattern.compile("[a-z0-9._-]{1," + Limits.MAX_PERMISSION_LENGTH + "}");

    private CommandText() {}

    /** Strips surrounding space and one or more leading slashes. */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String c = raw.strip();
        while (c.startsWith("/")) c = c.substring(1).strip();
        return c;
    }

    public static boolean hasControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 0x20 || ch == 0x7F) return true;
        }
        return false;
    }

    /**
     * Checks a command that was already passed through {@link #normalize}.
     *
     * @return a {@code mygui.validation.*} key, or null when the text is acceptable
     */
    public static String validate(String normalized) {
        if (normalized == null || normalized.isBlank() || normalized.length() > Limits.MAX_COMMAND_LENGTH || hasControl(normalized))
            return "mygui.validation.command";
        Matcher m = PLACEHOLDER.matcher(normalized);
        while (m.find()) if (!"player".equals(m.group(1))) return "mygui.validation.command_placeholder";
        return null;
    }

    /** Only http and https with a host, so a button can't start another program through a custom scheme. */
    public static boolean isWebUrl(String url) {
        if (url == null || url.isBlank() || url.length() > Limits.MAX_URL_LENGTH || hasControl(url)) return false;
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            return uri.getHost() != null && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** Lowercase node, no wildcards. Callers lowercase before storing. */
    public static boolean isPermission(String node) {
        return node != null && PERMISSION.matcher(node).matches();
    }

    public static String permission(String raw) {
        if (raw == null) return null;
        String n = raw.strip().toLowerCase(Locale.ROOT);
        return n.isEmpty() ? null : n;
    }

    public static String firstToken(String command) {
        String n = normalize(command);
        if (n == null || n.isEmpty()) return "";
        int sp = n.indexOf(' ');
        return sp < 0 ? n : n.substring(0, sp);
    }

    /** {@code null} means the default (show the button normally). */
    public static String whenDenied(String value) {
        if (value == null || value.isBlank()) return null;
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "normal" -> null;
            case "disabled" -> "disabled";
            case "hidden" -> "hidden";
            default -> value.strip().toLowerCase(Locale.ROOT);
        };
    }

    public static boolean whenDeniedOk(String value) {
        if (value == null || value.isBlank()) return true;
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "normal", "disabled", "hidden" -> true;
            default -> false;
        };
    }
}
