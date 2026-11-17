package io.zfzfg.mygui.server;

import io.zfzfg.mygui.common.model.GuiDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code /mygui list} keeps a page of 10 and can filter that same set by id or title. */
class GuiListTest {
    @TempDir
    Path temp;

    @Test
    void pagesStayTenAndAFilterDoesNotShowOtherGuis() throws Exception {
        TestServer t = new TestServer(temp);
        save(t, "99", "digits");
        save(t, "bazaar", "Night Shop");
        for (int i = 1; i <= 15; i++) save(t, "g" + (i < 10 ? "0" + i : i), "g" + (i < 10 ? "0" + i : i));
        save(t, "other", "Hello");
        for (char c = 'a'; c <= 'l'; c++) save(t, "shop_" + c, "shop_" + c);
        t.server.reload(Map.of());

        GuiList.Page all = t.server.listPage(List.of());
        GuiList.Page page2 = t.server.listPage(List.of("2"));
        assertEquals(30, all.total());
        assertEquals(1, all.page());
        assertEquals(3, all.pages());
        assertEquals(10, all.rows().size());
        assertEquals(List.of("g09", "g10", "g11", "g12", "g13", "g14", "g15", "other", "shop_a", "shop_b"), ids(page2));
        assertEquals(2, page2.page());
        assertEquals(3, page2.pages());
        assertEquals(30, page2.total());
        assertEquals(ids(all), ids(t.server.listPage(List.of("0"))));
        assertEquals(ids(t.server.listPage(List.of("3"))), ids(t.server.listPage(List.of("99"))));
        assertEquals(List.of("99"), ids(t.server.listPage(List.of("99", "1"))));

        GuiList.Page shops = t.server.listPage(List.of("shop"));
        GuiList.Page shopsPage2 = t.server.listPage(List.of("ShOp", "2"));
        assertEquals(List.of("bazaar", "shop_a", "shop_b", "shop_c", "shop_d", "shop_e", "shop_f", "shop_g", "shop_h", "shop_i"), ids(shops));
        assertEquals("Night Shop", shops.rows().get(0).title());
        assertEquals(13, shops.total());
        assertEquals(List.of("shop_j", "shop_k", "shop_l"), ids(shopsPage2));
        assertEquals(2, shopsPage2.page());
        assertTrue(ids(shops).stream().noneMatch(id -> id.startsWith("g")));
        assertTrue(ids(shopsPage2).stream().noneMatch(id -> id.startsWith("g") || id.equals("other") || id.equals("99")));

        GuiList.Page none = t.server.listPage(List.of("zzzz-nope"));
        assertEquals(List.of(), none.rows());
        assertEquals(0, none.total());
        assertEquals("zzzz-nope", none.filter());
        assertFalse(none.invalid());

        assertTrue(t.server.listPage(List.of("shop", "next")).invalid());
        assertTrue(t.server.listPage(List.of("9999999999")).invalid());
        assertTrue(t.server.listPage(List.of("a", "b", "c")).invalid());
    }

    private static List<String> ids(GuiList.Page page) {
        return page.rows().stream().map(GuiList.Row::id).toList();
    }

    private static void save(TestServer t, String id, String title) throws Exception {
        GuiDefinition gui = new GuiDefinition();
        gui.id = id;
        gui.title = title;
        t.server.guis().save(gui);
    }
}
