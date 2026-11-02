package io.zfzfg.mygui.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/** Damaged variants of a GUI that uses every field. Shared with the other modules' tests. */
public final class FuzzGui {
    public static final int RUNS = Integer.getInteger("mygui.fuzz.runs", 300);

    /** The texture of the image element in {@link #RICH}. A server test has to store a real one under this name. */
    public static final String RICH_ICON = "0".repeat(64);

    public static final String RICH = """
            {"schema":6,"id":"rich","title":"Rich {player}","size":{"w":300,"h":200},"refresh":5,
             "background":{"color":"#F01A222D","color2":"#FF000000","border":"#FF334254","skin":"oak"},
             "elements":[
              {"id":"panel","type":"panel","rect":{"x":0,"y":0,"w":50,"h":50},"group":"g",
               "style":{"color":"#FF112233","hoverColor":"#FF112233","textColor":"#FF112233","hoverTextColor":"#FF112233",
                        "border":"#FF112233","color2":"#FF112233","align":"center","scale":2,"shadow":true,"fit":"cover","skin":"flat"},
               "playerEditable":["style.color"],"anim":{"preset":"fade","duration":100,"delay":10}},
              {"id":"run","type":"button","text":"Run {online}","tooltip":"Tip","rect":{"x":60,"y":0,"w":50,"h":20},
               "hoverSound":"minecraft:ui.button.click","clickSound":"minecraft:ui.button.click",
               "action":{"type":"run_console","command":"warp a","more":["warp b","warp c"],"permission":"mygui.public",
                         "closeAfter":true,"cooldown":3,"confirm":"Sure?","feedback":"Done","whenDenied":"disabled"}},
              {"id":"tpl","type":"button","rect":{"x":60,"y":25,"w":50,"h":20},"action":{"type":"run_player","ref":"shop_buy"}},
              {"id":"url","type":"button","rect":{"x":60,"y":50,"w":50,"h":20},"action":{"type":"open_url","url":"https://example.com/"}},
              {"id":"open","type":"button","rect":{"x":60,"y":75,"w":50,"h":20},"action":{"type":"open_gui","ref":"rich"}},
              {"id":"slider","type":"slider","rect":{"x":120,"y":0,"w":50,"h":12},"min":0,"max":10,"value":5},
              {"id":"toggle","type":"toggle","rect":{"x":120,"y":20,"w":50,"h":12},"checked":true},
              {"id":"input","type":"text_input","placeholder":"Name","rect":{"x":120,"y":40,"w":50,"h":16}},
              {"id":"image","type":"image","rect":{"x":120,"y":60,"w":16,"h":16},
               "style":{"icon":"0000000000000000000000000000000000000000000000000000000000000000"}},
              {"id":"item","type":"item","item":"minecraft:diamond","rect":{"x":140,"y":60,"w":16,"h":16}},
              {"id":"scroll","type":"scroll","rect":{"x":0,"y":100,"w":100,"h":50}},
              {"id":"child","type":"label","text":"Child","parent":"scroll","rect":{"x":2,"y":180,"w":50,"h":10}},
              {"id":"list","type":"scroll","rect":{"x":110,"y":100,"w":100,"h":50},"list":{"source":"online","limit":5,"rowHeight":12}},
              {"id":"row","type":"button","text":"{row.name} {online}","parent":"list","rect":{"x":112,"y":102,"w":50,"h":10},
               "action":{"type":"run_player","command":"warp x"}}
             ]}""";

    private static final List<JsonElement> REPLACEMENTS = List.of(
            JsonNull.INSTANCE, new JsonPrimitive(""), new JsonPrimitive("%nope%"), new JsonPrimitive(-1), new JsonPrimitive(Integer.MAX_VALUE),
            new JsonPrimitive(1e300), new JsonPrimitive(true), new JsonArray(), new JsonObject(), JsonParser.parseString("[null]"),
            new JsonPrimitive("x".repeat(5000)), new JsonPrimitive("../../evil\u0000\n"), new JsonPrimitive("{row.name}{row."));

    private FuzzGui() {}

    /** Calls {@code each} with the GUI after replacing every single value and removing every single key. */
    public static void everySingleDamage(String json, Consumer<String> each) {
        JsonElement root = JsonParser.parseString(json);
        List<List<Object>> paths = new ArrayList<>();
        collect(root, new ArrayList<>(), paths);
        for (List<Object> path : paths) {
            for (JsonElement replacement : REPLACEMENTS) each.accept(replaced(root, path, replacement).toString());
            if (path.getLast() instanceof String) each.accept(replaced(root, path, null).toString());
        }
    }

    /** The GUI with {@code damage} random values replaced. The same seed gives the same text. */
    public static String randomDamage(String json, long seed, int damage) {
        Random random = new Random(seed);
        JsonElement current = JsonParser.parseString(json);
        for (int i = 0; i < damage; i++) {
            List<List<Object>> paths = new ArrayList<>();
            collect(current, new ArrayList<>(), paths);
            if (paths.isEmpty()) break;
            current = replaced(current, paths.get(random.nextInt(paths.size())), REPLACEMENTS.get(random.nextInt(REPLACEMENTS.size())));
        }
        return current.toString();
    }

    private static void collect(JsonElement at, List<Object> path, List<List<Object>> out) {
        if (!path.isEmpty()) out.add(List.copyOf(path));
        if (at instanceof JsonObject object) {
            for (String key : object.keySet()) {
                path.add(key);
                collect(object.get(key), path, out);
                path.removeLast();
            }
        } else if (at instanceof JsonArray array) {
            for (int i = 0; i < array.size(); i++) {
                path.add(i);
                collect(array.get(i), path, out);
                path.removeLast();
            }
        }
    }

    /** A copy with the value at {@code path} replaced, or removed when {@code value} is null. */
    private static JsonElement replaced(JsonElement root, List<Object> path, JsonElement value) {
        JsonElement copy = root.deepCopy();
        JsonElement at = copy;
        for (Object step : path.subList(0, path.size() - 1))
            at = step instanceof String key ? at.getAsJsonObject().get(key) : at.getAsJsonArray().get((Integer) step);
        Object last = path.getLast();
        if (at instanceof JsonObject object) {
            if (value == null) object.remove((String) last);
            else object.add((String) last, value);
        } else {
            at.getAsJsonArray().set((Integer) last, value);
        }
        return copy;
    }
}
