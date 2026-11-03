package io.zfzfg.mygui.common;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** IDs von GUIs, Elementen und Aktionen. Sie landen in Dateinamen, daher streng. */
public final class Ids {
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    private static final Pattern CALL_REF = Pattern.compile("[a-z0-9_]{1,16}:[a-z0-9_]{1,32}");
    private static final Pattern RESOURCE = Pattern.compile("([a-z0-9_.-]{1,32}:)?[a-z0-9_./-]{1,96}");

    private Ids() {}

    /** A namespaced game id such as {@code minecraft:diamond}, used for items and sounds. */
    public static boolean isResource(String id) {
        return id != null && !id.contains("..") && RESOURCE.matcher(id).matches();
    }

    public static boolean isValid(String id) {
        return id != null && ID.matcher(id).matches();
    }

    /** {@code namespace:action} of a plugin function. */
    public static boolean isCallRef(String ref) {
        return ref != null && CALL_REF.matcher(ref).matches();
    }

    public static boolean isHash(String hash) {
        return hash != null && SHA256.matcher(hash).matches();
    }

    /** Macht aus beliebigem Text eine gültige ID (wie {@code safe()} im Texture Studio). */
    public static String sanitize(String s) {
        String v = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "_")
                .replaceAll("^_+|_+$", "");
        if (v.length() > 32) v = v.substring(0, 32);
        return v.isEmpty() ? "item" : v;
    }
}
