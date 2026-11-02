package io.zfzfg.mygui.common.protocol;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Limits;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/** Zerlegt große Daten in Chunk-Nachrichten und berechnet Hashes. */
public final class Chunks {
    private Chunks() {}

    /**
     * Baut die Bodies der Chunk-Nachrichten ({@code upload, seq, total, data}).
     * Der Aufrufer verpackt sie mit dem passenden Typ (editor.chunk oder texture.chunk).
     */
    public static List<JsonObject> split(String uploadId, byte[] data) {
        int total = Math.max(1, (data.length + Limits.CHUNK_RAW_BYTES - 1) / Limits.CHUNK_RAW_BYTES);
        List<JsonObject> out = new ArrayList<>(total);
        Base64.Encoder b64 = Base64.getEncoder();
        for (int seq = 0; seq < total; seq++) {
            int from = seq * Limits.CHUNK_RAW_BYTES;
            int len = Math.min(Limits.CHUNK_RAW_BYTES, data.length - from);
            byte[] part = new byte[Math.max(0, len)];
            if (len > 0) System.arraycopy(data, from, part, 0, len);
            JsonObject body = new JsonObject();
            body.addProperty("upload", uploadId);
            body.addProperty("seq", seq);
            body.addProperty("total", total);
            body.addProperty("data", b64.encodeToString(part));
            out.add(body);
        }
        return out;
    }

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }
}
