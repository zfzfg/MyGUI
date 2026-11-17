package io.zfzfg.mygui.server;

import com.google.gson.JsonObject;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.protocol.Envelope;
import io.zfzfg.mygui.common.protocol.EnvelopeCodec;
import io.zfzfg.mygui.common.protocol.Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Who may send which request, written out as data. A new client message needs a row here and in
 * {@link ProtocolFuzzTest#SERVERBOUND}, otherwise {@link #everyClientMessageIsListed} fails.
 */
class PermissionMatrixTest {
    private static final String C = Permissions.CREATOR, M = Permissions.MANAGE, V = Permissions.VERSIONS;

    /** Message to the single permissions that allow it. */
    private static final Map<String, Set<String>> MATRIX = Map.ofEntries(
            Map.entry(Protocol.EDITOR_LIST, Set.of(C, M)),
            Map.entry(Protocol.EDITOR_LOAD, Set.of(C)),
            Map.entry(Protocol.EDITOR_CHUNK, Set.of(C)),
            Map.entry(Protocol.EDITOR_COMMIT, Set.of(C)),
            Map.entry(Protocol.EDITOR_SUGGEST, Set.of(C)),
            Map.entry(Protocol.EDITOR_TEST, Set.of(C)),
            Map.entry(Protocol.EDITOR_RESOLVE, Set.of(C)),
            Map.entry(Protocol.EDITOR_RELEASE, Set.of(C)),
            Map.entry(Protocol.EDITOR_DELETE, Set.of(C, M)),
            Map.entry(Protocol.EDITOR_RESET, Set.of(C, M)),
            Map.entry(Protocol.EDITOR_VERSION_DELETE, Set.of(C, M)),
            Map.entry(Protocol.EDITOR_ACCESS, Set.of(M)),
            Map.entry(Protocol.EDITOR_VERSIONS, Set.of(V)),
            Map.entry(Protocol.LOOK_LIST, Set.of(Permissions.CUSTOMIZE)),
            Map.entry(Protocol.LOOK_SET, Set.of(Permissions.CUSTOMIZE)),
            Map.entry(Protocol.LOOK_GROUP, Set.of(C)),
            Map.entry(Protocol.LOOK_ALIAS, Set.of(C)),
            Map.entry(Protocol.KEYS_SET, Set.of(M)),
            Map.entry(Protocol.KEYS_CLEAR, Set.of(M)));

    /** Messages for every player. Their own handlers check what is inside. */
    private static final Set<String> OPEN_TO_ALL = Set.of(Protocol.HELLO, Protocol.GUI_CLICK, Protocol.GUI_CLOSED, Protocol.GUI_CUSTOM, Protocol.TEXTURE_REQUEST,
            Protocol.KEYS_LIST, Protocol.KEYS_ACTIVATE);

    /** Only the server sends these. */
    private static final Set<String> CLIENTBOUND = Set.of(Protocol.WELCOME, Protocol.ERROR, Protocol.TOAST, Protocol.GUI_OPEN, Protocol.GUI_CLOSE,
            Protocol.GUI_UPDATE, Protocol.GUI_OPEN_URL, Protocol.GUI_CUSTOM_RESULT, Protocol.TEXTURE_CHUNK, Protocol.EDITOR_OPEN, Protocol.EDITOR_LIST_RESULT,
            Protocol.EDITOR_LOAD_RESULT, Protocol.EDITOR_SAVED, Protocol.EDITOR_REJECTED, Protocol.EDITOR_VERSIONS_RESULT, Protocol.EDITOR_SUGGEST_RESULT, Protocol.EDITOR_RESOLVE_RESULT,
            Protocol.LOOK_OPEN, Protocol.LOOK_LIST_RESULT, Protocol.KEYS_SYNC);

    /** Handled apart from the matrix because it answers with an error, not a rejection. */
    private static final Set<String> VIEW = Set.of(Protocol.GUI_VIEW);

    @TempDir
    Path dir;
    int servers;

    private static boolean deniedIn(List<byte[]> packets) throws Exception {
        for (byte[] packet : packets) {
            Envelope env = EnvelopeCodec.decode(packet, Limits.MAX_CLIENTBOUND_PACKET);
            if ("mygui.error.no_permission".equals(env.str("key"))) return true;
        }
        return false;
    }

    private boolean denied(String role, String type) throws Exception {
        TestServer t = new TestServer(dir.resolve("s" + servers++));
        GuiDefinition gui = new GuiDefinition();
        gui.id = "shop";
        t.server.guis().save(gui);
        t.server.reload(Map.of());
        t.platform.perms.add(role);
        t.hello();
        int before = t.platform.sent.size();
        JsonObject body = new JsonObject();
        body.addProperty("gui", "shop");
        t.receive(type, body);
        return deniedIn(new ArrayList<>(t.platform.sent.subList(before, t.platform.sent.size())));
    }

    @Test
    void everyEditorRequestFollowsTheMatrix() throws Exception {
        for (var row : MATRIX.entrySet()) {
            for (String role : List.of(C, M, V, Permissions.ADMIN, Permissions.USE_ALL, Permissions.COMMAND_CONSOLE, Permissions.CUSTOMIZE, Permissions.PUBLIC, "none")) {
                assertEquals(!row.getValue().contains(role), denied(role, row.getKey()), row.getKey() + " as " + role);
            }
        }
    }

    @Test
    void viewingOldVersionsNeedsTheVersionsRight() throws Exception {
        assertFalse(denied(V, Protocol.GUI_VIEW));
        for (String role : List.of(C, M, "none")) assertTrue(denied(role, Protocol.GUI_VIEW), role);
    }

    @Test
    void everyClientMessageIsListed() throws Exception {
        Set<String> known = new TreeSet<>(MATRIX.keySet());
        known.addAll(OPEN_TO_ALL);
        known.addAll(CLIENTBOUND);
        known.addAll(VIEW);
        Set<String> constants = new TreeSet<>();
        for (Field field : Protocol.class.getFields()) {
            String name = field.getName();
            if (field.getType() != String.class || !Modifier.isStatic(field.getModifiers())) continue;
            if (name.equals("NAMESPACE") || name.equals("CHANNEL") || name.startsWith("KIND_") || name.startsWith("SERVER_")) continue;
            constants.add((String) field.get(null));
        }
        assertEquals(constants, known, "a new message needs a row in this test");

        Set<String> serverbound = new TreeSet<>(constants);
        serverbound.removeAll(CLIENTBOUND);
        assertEquals(serverbound, new TreeSet<>(ProtocolFuzzTest.SERVERBOUND));
    }
}
