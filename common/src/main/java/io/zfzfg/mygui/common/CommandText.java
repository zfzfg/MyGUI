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

    /** Strips surrounding space and one or more leading slashes. One pass, so a slash-heavy text stays linear. */
    public static String normalize(String raw) {
        if (raw == null) return null;
        int end = raw.length();
        while (end > 0 && Character.isWhitespace(raw.charAt(end - 1))) end--;
        int start = 0;
        while (start < end && (raw.charAt(start) == '/' || Character.isWhitespace(raw.charAt(start)))) start++;
        return raw.substring(start, end);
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

    /**
     * Only http and https with a host, so a button can't start another program through a custom scheme.
     * User info is rejected: {@code https://trusted.example@evil.example} is a real https URL whose host is the part after {@code @}.
     * An {@code @} in the path or query is the page's own text and stays allowed.
     * A numeric IP host is rejected unless it is canonical dotted decimal: {@code http://2130706433/},
     * {@code http://0x7f000001/} and {@code http://0177.0.0.1/} all name 127.0.0.1 in old
     * {@code inet_aton} forms (single number, hex, or leading-zero octal), so those forms stay out
     * while {@code http://127.0.0.1/} and ordinary names stay allowed.
     * A bracketed IP literal such as {@code http://[::1]/} or {@code http://[::ffff:127.0.0.1]/} stays out too.
     * A port, when present, must be in 1..65535; port 0 and ports above 65535 name no reachable service.
     */
    public static boolean isWebUrl(String url) {
        if (url == null || url.isBlank() || url.length() > Limits.MAX_URL_LENGTH || hasControl(url)) return false;
        if (url.indexOf('\\') >= 0) return false;
        try {
            URI uri = new URI(url);
            if (uri.getUserInfo() != null) return false;
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (host == null || host.isBlank()) return false;
            // A bracketed IP literal ("[::1]") is neither a DNS name nor dotted decimal. URI keeps the brackets.
            if (host.startsWith("[") || host.indexOf(':') >= 0) return false;
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return false;
            int port = uri.getPort();
            if (port != -1 && (port < 1 || port > 65535)) return false;
            return !isNonCanonicalNumericHost(host);
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** True when every label is a decimal or {@code 0x} hex number but the host is not dotted decimal. */
    private static boolean isNonCanonicalNumericHost(String host) {
        String h = host.length() > 1 && host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        String[] parts = h.split("\\.", -1);
        for (String part : parts) if (!isIpNumber(part)) return false;
        if (parts.length != 4) return true;
        for (String part : parts) {
            if (part.length() > 1 && part.charAt(0) == '0') return true;
            for (int i = 0; i < part.length(); i++) if (part.charAt(i) < '0' || part.charAt(i) > '9') return true;
        }
        return false;
    }

    private static boolean isIpNumber(String part) {
        if (part.isEmpty()) return false;
        if (part.length() >= 2 && part.charAt(0) == '0' && (part.charAt(1) == 'x' || part.charAt(1) == 'X')) {
            for (int i = 2; i < part.length(); i++) {
                char c = part.charAt(i);
                boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                if (!hex) return false;
            }
            return true;
        }
        for (int i = 0; i < part.length(); i++) if (part.charAt(i) < '0' || part.charAt(i) > '9') return false;
        return true;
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
