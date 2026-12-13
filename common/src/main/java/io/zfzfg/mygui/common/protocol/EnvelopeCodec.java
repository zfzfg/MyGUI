package io.zfzfg.mygui.common.protocol;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.zfzfg.mygui.common.GuiCodec;
import io.zfzfg.mygui.common.Limits;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Byte-Format: 1 Byte Flags (Bit 0 = gzip), danach UTF-8-JSON.
 * Ab {@link #GZIP_THRESHOLD} Bytes wird komprimiert.
 */
public final class EnvelopeCodec {
    /** Keeps an explicit JSON null: {@code look.set} and {@code look.alias} use it to clear a value. */
    // serializeSpecialFloatingPointValues: a hand-edited released GUI can carry 1e999 or NaN into gui.open; encoding must not throw.
    private static final com.google.gson.Gson WIRE = new com.google.gson.GsonBuilder().disableHtmlEscaping().serializeNulls().serializeSpecialFloatingPointValues().create();
    public static final int FLAG_GZIP = 1;
    public static final int GZIP_THRESHOLD = 8 * 1024;
    private static final int MAX_DEPTH = 32;

    private EnvelopeCodec() {}

    public static byte[] encode(Envelope env) {
        return frame(jsonBytes(env));
    }

    /**
     * Encodes like {@link #encode(Envelope)} and refuses anything the receiving decode would refuse:
     * the inflated JSON over {@code maxInflatedBytes} or the framed packet over {@code maxPacketBytes}.
     * The inflated check matters because gzip can make a huge packet tiny on the wire.
     */
    public static byte[] encode(Envelope env, int maxInflatedBytes, int maxPacketBytes) throws ProtocolException {
        byte[] json = jsonBytes(env);
        if (json.length > maxInflatedBytes) throw new ProtocolException("inflated packet too large");
        byte[] out = frame(json);
        if (out.length > maxPacketBytes) throw new ProtocolException("packet too large: " + out.length);
        return out;
    }

    private static byte[] jsonBytes(Envelope env) {
        JsonObject root = new JsonObject();
        root.addProperty("p", env.protocol());
        root.addProperty("t", env.type());
        if (env.id() != null) root.addProperty("id", env.id());
        root.add("body", env.body());
        return WIRE.toJson(root).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] frame(byte[] json) {
        boolean gzip = json.length >= GZIP_THRESHOLD;
        byte[] payload = gzip ? gzip(json) : json;
        byte[] out = new byte[payload.length + 1];
        out[0] = (byte) (gzip ? FLAG_GZIP : 0);
        System.arraycopy(payload, 0, out, 1, payload.length);
        return out;
    }

    /**
     * @param maxPacket größte erlaubte Paketgröße (z. B. {@link Limits#MAX_SERVERBOUND_PACKET})
     */
    public static Envelope decode(byte[] data, int maxPacket) throws ProtocolException {
        if (data == null || data.length < 2) throw new ProtocolException("empty packet");
        if (data.length > maxPacket) throw new ProtocolException("packet too large: " + data.length);
        int flags = data[0] & 0xFF;
        if ((flags & ~FLAG_GZIP) != 0) throw new ProtocolException("unknown flags: " + flags);
        byte[] json = (flags & FLAG_GZIP) != 0 ? gunzip(data, 1, Limits.MAX_INFLATED_BYTES) : slice(data, 1);
        JsonElement tree;
        try {
            tree = JsonParser.parseString(new String(json, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new ProtocolException("invalid json");
        }
        if (!tree.isJsonObject()) throw new ProtocolException("not an object");
        if (depth(tree, 0) > MAX_DEPTH) throw new ProtocolException("json too deep");
        JsonObject root = tree.getAsJsonObject();
        if (!(root.get("p") instanceof JsonPrimitive pField) || !pField.isNumber())
            throw new ProtocolException("invalid header");
        int p;
        try {
            var value = new BigDecimal(pField.getAsNumber().toString());
            if (value.stripTrailingZeros().scale() > 0) throw new ProtocolException("invalid header");
            p = value.intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new ProtocolException("invalid header");
        }
        if (!(root.get("t") instanceof JsonPrimitive tField) || !tField.isString())
            throw new ProtocolException("invalid header");
        String t = tField.getAsString();
        String id = null;
        if (root.has("id")) {
            if (!(root.get("id") instanceof JsonPrimitive idField) || !idField.isString())
                throw new ProtocolException("invalid header");
            id = idField.getAsString();
        }
        JsonObject body = new JsonObject();
        if (root.has("body")) {
            if (!root.get("body").isJsonObject()) throw new ProtocolException("invalid body");
            body = root.getAsJsonObject("body");
        }
        if (t.length() > 64 || (id != null && id.length() > 64)) throw new ProtocolException("header too long");
        return new Envelope(p, t, id, body);
    }

    private static int depth(JsonElement e, int d) {
        if (d > MAX_DEPTH) return d;
        int max = d;
        if (e.isJsonObject()) for (var entry : e.getAsJsonObject().entrySet()) max = Math.max(max, depth(entry.getValue(), d + 1));
        else if (e.isJsonArray()) for (JsonElement c : e.getAsJsonArray()) max = Math.max(max, depth(c, d + 1));
        return max;
    }

    private static byte[] slice(byte[] data, int from) {
        byte[] out = new byte[data.length - from];
        System.arraycopy(data, from, out, 0, out.length);
        return out;
    }

    static byte[] gzip(byte[] data) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length / 3 + 16);
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(data);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bos.toByteArray();
    }

    static byte[] gunzip(byte[] data, int offset, int limit) throws ProtocolException {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(data, offset, data.length - offset))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > limit) throw new ProtocolException("inflated packet too large");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new ProtocolException("invalid gzip");
        }
    }

    public static final class ProtocolException extends Exception {
        public ProtocolException(String message) {
            super(message);
        }
    }
}
