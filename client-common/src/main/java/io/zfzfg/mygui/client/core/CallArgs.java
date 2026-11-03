package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;
import io.zfzfg.mygui.common.model.Action;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The rows of a plugin action's values. The inspector addresses them by position, because a name changes while it is typed. */
public final class CallArgs {
    private CallArgs() {}

    public static List<String> names(Action action) {
        return action.args == null ? List.of() : new ArrayList<>(action.args.keySet());
    }

    /** @return false at the limit */
    public static boolean add(Action action) {
        if (action.args != null && action.args.size() >= Limits.MAX_CALL_ARGS) return false;
        Map<String, String> args = action.args == null ? new LinkedHashMap<>() : new LinkedHashMap<>(action.args);
        int n = args.size() + 1;
        while (args.containsKey("value" + n)) n++;
        args.put("value" + n, "");
        action.args = args;
        return true;
    }

    public static void remove(Action action, int row) {
        List<String> names = names(action);
        if (row < 0 || row >= names.size()) return;
        Map<String, String> args = new LinkedHashMap<>(action.args);
        args.remove(names.get(row));
        action.args = args.isEmpty() ? null : args;
    }

    /** Keeps the row's place. @return false when the name is invalid or taken, nothing changes then */
    public static boolean rename(Action action, int row, String name) {
        List<String> names = names(action);
        if (row < 0 || row >= names.size() || !Ids.isValid(name)) return false;
        String old = names.get(row);
        if (name.equals(old)) return true;
        if (names.contains(name)) return false;
        Map<String, String> args = new LinkedHashMap<>();
        for (var entry : action.args.entrySet()) args.put(entry.getKey().equals(old) ? name : entry.getKey(), entry.getValue());
        action.args = args;
        return true;
    }

    public static void setValue(Action action, int row, String value) {
        List<String> names = names(action);
        if (row >= 0 && row < names.size()) action.args.put(names.get(row), value);
    }
}
