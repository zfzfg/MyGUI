package io.zfzfg.mygui.common;

import io.zfzfg.mygui.common.validation.ValidationContext;
import io.zfzfg.mygui.common.model.Action;
import io.zfzfg.mygui.common.model.ActionType;
import io.zfzfg.mygui.common.model.Anim;
import io.zfzfg.mygui.common.model.Element;
import io.zfzfg.mygui.common.model.ElementType;
import io.zfzfg.mygui.common.model.GuiDefinition;
import io.zfzfg.mygui.common.model.Rect;
import io.zfzfg.mygui.common.validation.GuiValidator;
import io.zfzfg.mygui.common.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every rule of the validator on its own, right at its limit. Found through mutation testing:
 * removing most colour checks or moving most limits by one broke no test before.
 */
class ValidatorRulesTest {
    private static List<String> stateIssues(ElementType type, java.util.function.Consumer<Element> setup) {
        Element e = new Element("e", type, new Rect(0, 0, 20, 20));
        setup.accept(e);
        GuiDefinition g = new GuiDefinition();
        g.id = "gui";
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.add(e);
        return GuiValidator.validate(g, null, null).stream().map(ValidationIssue::key).toList();
    }

    @Test
    void stateBindingsOnlyFitTheirTypes() {
        assertEquals(List.of(), stateIssues(ElementType.BUTTON, e -> {
            e.bind = new Element.Bindings();
            e.bind.selected = "gui.id";
            e.bind.selectedValue = "any text, also with spaces";
            e.bind.enabled = "param.ok";
            e.bind.variant = "param.state";
        }));
        assertTrue(stateIssues(ElementType.LABEL, e -> {
            e.bind = new Element.Bindings();
            e.bind.selected = "gui.id";
        }).contains("mygui.validation.bind_type"));
        assertTrue(stateIssues(ElementType.LABEL, e -> {
            e.bind = new Element.Bindings();
            e.bind.enabled = "param.ok";
        }).contains("mygui.validation.bind_type"));
        assertTrue(stateIssues(ElementType.IMAGE, e -> {
            e.bind = new Element.Bindings();
            e.bind.variant = "param.ok";
        }).contains("mygui.validation.bind_type"));
    }

    @Test
    void aComparedTextNeedsSomethingToCompare() {
        assertTrue(stateIssues(ElementType.BUTTON, e -> {
            e.bind = new Element.Bindings();
            e.bind.selectedValue = "x";
        }).contains("mygui.validation.bind_selected_value"));
        assertTrue(stateIssues(ElementType.BUTTON, e -> {
            e.bind = new Element.Bindings();
            e.bind.selected = "gui.id";
            e.bind.selectedValue = "x".repeat(Limits.MAX_TEXT_LENGTH + 1);
        }).contains("mygui.validation.bind_selected_value"));
    }

    @Test
    void variantsAndSelectedColorsAreChecked() {
        assertEquals(List.of(), stateIssues(ElementType.BUTTON, e -> e.style.variant = "danger"));
        assertEquals(List.of("mygui.validation.variant"), stateIssues(ElementType.BUTTON, e -> e.style.variant = "pink"));
        assertEquals(List.of("mygui.validation.color"), stateIssues(ElementType.BUTTON, e -> e.style.selectedColor = "red"));
    }

    @Test
    void aProgressBarIsCheckedLikeARange() {
        assertEquals(List.of(), stateIssues(ElementType.PROGRESS, e -> {
            e.value = 50.0;
            e.bind = new Element.Bindings();
            e.bind.value = "param.v";
            e.bind.min = "param.lo";
            e.bind.max = "param.hi";
            e.bind.variant = "param.state";
        }));
        assertTrue(stateIssues(ElementType.PROGRESS, e -> {
            e.min = 10.0;
            e.max = 5.0;
        }).contains("mygui.validation.slider_range"));
        assertTrue(stateIssues(ElementType.PROGRESS, e -> e.style.barColor = "red").contains("mygui.validation.color"));
        assertTrue(stateIssues(ElementType.PROGRESS, e -> {
            e.bind = new Element.Bindings();
            e.bind.enabled = "param.a";
        }).contains("mygui.validation.bind_type"));
        assertFalse(InputRules.isInput(new Element("p", ElementType.PROGRESS, new Rect())), "nothing for a click to read");
    }

    @Test
    void aProgressValueMustStayInsideItsRange() {
        assertEquals(List.of("mygui.validation.input_value"), stateIssues(ElementType.PROGRESS, e -> {
            e.min = 50.0;
            e.max = 60.0;
            e.value = 5.0;
        }));
        assertEquals(List.of("mygui.validation.input_value"), stateIssues(ElementType.PROGRESS, e -> {
            e.min = 50.0;
            e.max = 60.0;
            e.value = 61.0;
        }));
        assertEquals(List.of("mygui.validation.input_value"), stateIssues(ElementType.PROGRESS, e -> {
            e.max = 10.0;
            e.value = 999.0;
        }));
        assertEquals(List.of("mygui.validation.input_value"), stateIssues(ElementType.PROGRESS, e -> e.value = -1.0),
                "below the default range");
        assertEquals(List.of("mygui.validation.input_value"), stateIssues(ElementType.PROGRESS, e -> e.value = 101.0),
                "above the default range");
        assertEquals(List.of(), stateIssues(ElementType.PROGRESS, e -> e.value = null));
        assertEquals(List.of(), stateIssues(ElementType.PROGRESS, e -> e.value = 0.0));
        assertEquals(List.of(), stateIssues(ElementType.PROGRESS, e -> e.value = 100.0));
        assertEquals(List.of(), stateIssues(ElementType.PROGRESS, e -> {
            e.min = 50.0;
            e.max = 60.0;
            e.value = 50.0;
        }));
        assertEquals(List.of(), stateIssues(ElementType.PROGRESS, e -> {
            e.min = 50.0;
            e.max = 60.0;
            e.value = 60.0;
        }));
    }

    @Test
    void onlyAnItemHasACount() {
        assertEquals(List.of(), stateIssues(ElementType.ITEM, e -> {
            e.item = "minecraft:stone";
            e.bind = new Element.Bindings();
            e.bind.count = "param.n";
        }));
        assertTrue(stateIssues(ElementType.BUTTON, e -> {
            e.bind = new Element.Bindings();
            e.bind.count = "param.n";
        }).contains("mygui.validation.bind_type"));
    }

    @Test
    void dialogTextsAreLimited() {
        String tooLong = "x".repeat(Limits.MAX_TEXT_LENGTH + 1);
        assertEquals(List.of("mygui.validation.text_length"), stateIssues(ElementType.BUTTON, e -> {
            e.action = new Action(ActionType.CLOSE, null);
            e.action.confirmYes = tooLong;
        }));
        assertEquals(List.of("mygui.validation.text_length"), stateIssues(ElementType.BUTTON, e -> {
            e.action = new Action(ActionType.CLOSE, null);
            e.action.confirmNo = tooLong;
        }));
    }
    private static final String BAD_COLOR = "red", GOOD_COLOR = "#FF112233";
    private static final String HASH = "ab".repeat(32);

    private static GuiDefinition gui() {
        GuiDefinition g = new GuiDefinition();
        g.id = "gui";
        g.size = new GuiDefinition.Size(100, 100);
        g.elements.add(new Element("e", ElementType.PANEL, new Rect(0, 0, 10, 10)));
        return g;
    }

    private static Element first(GuiDefinition g) {
        return g.elements.getFirst();
    }

    private static List<String> keys(Consumer<GuiDefinition> change) {
        GuiDefinition g = gui();
        change.accept(g);
        return GuiValidator.validate(g, null, null).stream().map(ValidationIssue::key).toList();
    }

    private static void rejected(String key, Consumer<GuiDefinition> change) {
        assertEquals(List.of(key), keys(change));
    }

    private static void accepted(Consumer<GuiDefinition> change) {
        assertEquals(List.of(), keys(change));
    }

    @Test
    void guiHeaderLimits() {
        accepted(g -> {});
        rejected("mygui.validation.schema", g -> g.schema = GuiDefinition.SCHEMA - 1);
        rejected("mygui.validation.gui_id", g -> g.id = "Bad Id");
        rejected("mygui.validation.gui_id", g -> g.id = null);
        rejected("mygui.validation.title_length", g -> g.title = null);
        accepted(g -> g.title = "x".repeat(Limits.MAX_TITLE_LENGTH));
        rejected("mygui.validation.title_length", g -> g.title = "x".repeat(Limits.MAX_TITLE_LENGTH + 1));
        rejected("mygui.validation.placeholder_unknown", g -> g.title = "{nope}");
    }

    @Test
    void refreshLimits() {
        accepted(g -> g.refresh = null);
        accepted(g -> g.refresh = 0);
        accepted(g -> g.refresh = Limits.MIN_REFRESH_SECONDS);
        accepted(g -> g.refresh = Limits.MAX_REFRESH_SECONDS);
        rejected("mygui.validation.refresh", g -> g.refresh = -1);
        rejected("mygui.validation.refresh", g -> g.refresh = Limits.MAX_REFRESH_SECONDS + 1);
    }

    @Test
    void sizeLimitsAndTheStopBehindThem() {
        GuiDefinition.Size[] good = {new GuiDefinition.Size(100, Limits.MIN_GUI_SIZE), new GuiDefinition.Size(Limits.MAX_GUI_WIDTH, Limits.MAX_GUI_HEIGHT)};
        accepted(g -> {
            g.size = good[1];
        });
        for (GuiDefinition.Size bad : new GuiDefinition.Size[]{null, new GuiDefinition.Size(Limits.MIN_GUI_SIZE - 1, 100), new GuiDefinition.Size(100, Limits.MIN_GUI_SIZE - 1),
                new GuiDefinition.Size(Limits.MAX_GUI_WIDTH + 1, 100), new GuiDefinition.Size(100, Limits.MAX_GUI_HEIGHT + 1)}) {
            // Elements cannot be checked against a size that makes no sense, so this is the only finding
            assertEquals(List.of("mygui.validation.gui_size"), keys(g -> {
                g.size = bad;
                first(g).rect = null;
            }));
        }
        accepted(g -> {
            g.size = new GuiDefinition.Size(Limits.MIN_GUI_SIZE, Limits.MIN_GUI_SIZE);
            first(g).rect = new Rect(0, 0, Limits.MIN_GUI_SIZE, Limits.MIN_GUI_SIZE);
        });
    }

    @Test
    void backgroundFields() {
        rejected("mygui.validation.color", g -> g.background.color = BAD_COLOR);
        rejected("mygui.validation.color", g -> g.background.border = BAD_COLOR);
        rejected("mygui.validation.color", g -> g.background.color2 = BAD_COLOR);
        rejected("mygui.validation.texture", g -> g.background.texture = "abc");
        rejected("mygui.validation.skin", g -> g.background.skin = "nope");
        accepted(g -> {
            g.background.color2 = GOOD_COLOR;
            g.background.texture = HASH;
            g.background.skin = Skins.IDS.getFirst();
        });
        accepted(g -> g.background = null);
        accepted(g -> g.elements = null);
    }

    @Test
    void flatIsNotAGuiBackgroundSkin() {
        rejected("mygui.validation.skin", g -> g.background.skin = Skins.FLAT);
        for (String id : Skins.IDS) accepted(g -> g.background.skin = id);
        accepted(g -> first(g).style.skin = Skins.FLAT);
    }

    @Test
    void elementCountLimit() {
        accepted(g -> {
            for (int i = 1; i < Limits.MAX_ELEMENTS; i++) g.elements.add(new Element("e" + i, ElementType.PANEL, new Rect(0, 0, 1, 1)));
        });
        rejected("mygui.validation.too_many_elements", g -> {
            for (int i = 1; i <= Limits.MAX_ELEMENTS; i++) g.elements.add(new Element("e" + i, ElementType.PANEL, new Rect(0, 0, 1, 1)));
        });
    }

    @Test
    void oversizedGuiStopsAfterTooManyElements() {
        GuiDefinition g = gui();
        // Top-level findings collected before the cap are kept; per-element ones are not.
        g.title = null;
        first(g).rect = null;
        for (int i = 1; i <= Limits.MAX_ELEMENTS; i++)
            g.elements.add(new Element("e" + i, ElementType.PANEL, null));
        assertEquals(List.of("mygui.validation.title_length", "mygui.validation.too_many_elements"),
                GuiValidator.validate(g, null, null).stream().map(ValidationIssue::key).toList());
        // A normal-sized GUI still reports every element problem.
        GuiDefinition normal = gui();
        first(normal).rect = null;
        normal.elements.add(new Element("e2", ElementType.PANEL, null));
        assertEquals(List.of("mygui.validation.outside", "mygui.validation.outside"),
                GuiValidator.validate(normal, null, null).stream().map(ValidationIssue::key).toList());
    }

    @Test
    void elementIdsAndTypes() {
        rejected("mygui.validation.element_id", g -> first(g).id = "Bad Id");
        rejected("mygui.validation.element_id_duplicate", g -> g.elements.add(new Element("e", ElementType.PANEL, new Rect(0, 0, 1, 1))));
        rejected("mygui.validation.element_type", g -> first(g).type = null);
    }

    @Test
    void rectLimits() {
        accepted(g -> first(g).rect = new Rect(0, 0, 100, 100));
        accepted(g -> first(g).rect = new Rect(99, 99, 1, 1));
        accepted(g -> first(g).rect = new Rect(0, 0, 1, 1));
        for (Rect bad : new Rect[]{null, new Rect(0, 0, 0, 5), new Rect(0, 0, 5, 0), new Rect(-1, 0, 5, 5), new Rect(0, -1, 5, 5), new Rect(96, 0, 5, 5), new Rect(0, 96, 5, 5)})
            rejected("mygui.validation.outside", g -> first(g).rect = bad);
    }

    @Test
    void rectEdgesDoNotWrapAround() {
        // x + w and y + h overflow int: as a plain int sum the far edge comes back negative and looks inside
        rejected("mygui.validation.outside", g -> first(g).rect = new Rect(2_000_000_000, 0, 2_000_000_000, 5));
        rejected("mygui.validation.outside", g -> first(g).rect = new Rect(0, 2_000_000_000, 5, 2_000_000_000));
        rejected("mygui.validation.outside", g -> {
            g.elements.add(new Element("s", ElementType.SCROLL, new Rect(0, 0, 50, 50)));
            first(g).parent = "s";
            first(g).rect = new Rect(0, 2_000_000_000, 5, 2_000_000_000);
        });
    }

    @Test
    void aStackThatOverflowsIntStillReportsStackOverflow() {
        GuiDefinition g = new GuiDefinition();
        g.id = "gui";
        g.size = new GuiDefinition.Size(100, 100);
        Element box = new Element("box", ElementType.PANEL, new Rect(0, 0, 10, 10));
        box.stack = new Element.StackConfig();
        g.elements.add(box);
        for (String memberId : new String[]{"a", "b"}) {
            Element member = new Element(memberId, ElementType.LABEL, new Rect(0, 0, 10, 1_500_000_000));
            member.stackIn = "box";
            g.elements.add(member);
        }
        // The members also stick out of the GUI, but the overflow must not hide the stack finding
        assertTrue(GuiValidator.validate(g, null, null).stream().map(ValidationIssue::key).toList().contains("mygui.validation.stack_overflow"));
    }

    @Test
    void scrollChildrenMayReachBelowTheGuiUpToTheLimit() {
        Consumer<GuiDefinition> scroll = g -> {
            g.elements.add(new Element("s", ElementType.SCROLL, new Rect(0, 0, 50, 50)));
            first(g).parent = "s";
        };
        accepted(scroll.andThen(g -> first(g).rect = new Rect(0, Limits.MAX_SCROLL_BOTTOM - 5, 5, 5)));
        rejected("mygui.validation.outside", scroll.andThen(g -> first(g).rect = new Rect(0, Limits.MAX_SCROLL_BOTTOM - 4, 5, 5)));
        rejected("mygui.validation.scroll_parent", g -> first(g).parent = "nope");
        rejected("mygui.validation.scroll_parent", g -> {
            g.elements.add(new Element("p", ElementType.PANEL, new Rect(0, 0, 5, 5)));
            first(g).parent = "p";
        });
        rejected("mygui.validation.scroll_parent", g -> {
            g.elements.add(new Element("s", ElementType.SCROLL, new Rect(0, 0, 5, 5)));
            first(g).type = ElementType.SCROLL;
            first(g).parent = "s";
        });
    }

    @Test
    void textLimitsOnEveryTextField() {
        String ok = "x".repeat(Limits.MAX_TEXT_LENGTH), tooLong = ok + "x";
        accepted(g -> {
            first(g).text = ok;
            first(g).placeholder = ok;
            first(g).tooltip = ok;
        });
        rejected("mygui.validation.text_length", g -> first(g).text = tooLong);
        rejected("mygui.validation.text_length", g -> first(g).placeholder = tooLong);
        rejected("mygui.validation.text_length", g -> first(g).tooltip = tooLong);
    }

    @Test
    void placeholdersInEveryTextField() {
        accepted(g -> first(g).text = "{player} {online} {stat:deaths}");
        rejected("mygui.validation.placeholder_unknown", g -> first(g).text = "{nope}");
        rejected("mygui.validation.placeholder_unknown", g -> first(g).tooltip = "{nope}");
        rejected("mygui.validation.placeholder_unknown", g -> first(g).placeholder = "{nope}");
        rejected("mygui.validation.placeholder_row_outside", g -> first(g).text = "{row.name}");
        rejected("mygui.validation.placeholder_row_outside", g -> {
            g.elements.add(new Element("s", ElementType.SCROLL, new Rect(0, 0, 5, 5)));
            first(g).parent = "s";
            first(g).text = "{row.name}";
        });
        accepted(g -> {
            Element list = new Element("s", ElementType.SCROLL, new Rect(0, 0, 5, 5));
            list.list = new Element.ListConfig("src", 5, 12);
            g.elements.add(list);
            first(g).parent = "s";
            first(g).text = "{row.name}";
        });
    }

    @Test
    void placeholdersAfterAStrayClosingBraceAreChecked() {
        rejected("mygui.validation.placeholder_unknown", g -> first(g).text = "} {boguszz}");
        accepted(g -> first(g).text = "} {online}");
        rejected("mygui.validation.placeholder_row_outside", g -> first(g).text = "} {row.name}");
    }

    @Test
    void aCallArgumentAfterAStrayClosingBraceIsChecked() {
        rejected("mygui.validation.placeholder_row_outside", g -> {
            Element button = new Element("b", ElementType.BUTTON, new Rect(0, 20, 10, 10));
            button.action = new Action(ActionType.CALL, "demo:stop");
            button.action.args = java.util.Map.of("a", "} {row.name}");
            g.elements.add(button);
        });
    }

    @Test
    void papiNeedsThePluginAndTheAllowlist() {
        GuiDefinition g = gui();
        first(g).text = "{papi:eco}";
        assertEquals(List.of(), GuiValidator.validate(g, null, null));
        assertEquals(List.of("mygui.validation.papi_missing"), GuiValidator.validate(g, new ValidationContext(null, null, () -> false, p -> true, null, null, null)).stream().map(ValidationIssue::key).toList());
        assertEquals(List.of("mygui.validation.papi_not_allowed"), GuiValidator.validate(g, new ValidationContext(null, null, () -> true, p -> false, null, null, null)).stream().map(ValidationIssue::key).toList());
        assertEquals(List.of(), GuiValidator.validate(g, new ValidationContext(null, null, () -> true, "eco"::equals, null, null, null)));
    }

    @Test
    void listLimits() {
        Consumer<Element.ListConfig> none = l -> {};
        assertEquals(List.of("mygui.validation.list_not_scroll"), keys(g -> first(g).list = new Element.ListConfig("src", 5, 12)));
        accepted(g -> asList(g, none));
        accepted(g -> asList(g, l -> l.limit = 1));
        accepted(g -> asList(g, l -> l.limit = Limits.MAX_LIST_LIMIT));
        accepted(g -> asList(g, l -> l.rowHeight = Limits.MIN_ROW_HEIGHT));
        accepted(g -> asList(g, l -> l.rowHeight = Limits.MAX_ROW_HEIGHT));
        rejected("mygui.validation.list_limit", g -> asList(g, l -> l.limit = 0));
        rejected("mygui.validation.list_limit", g -> asList(g, l -> l.limit = Limits.MAX_LIST_LIMIT + 1));
        rejected("mygui.validation.list_limit", g -> asList(g, l -> l.limit = null));
        rejected("mygui.validation.list_row_height", g -> asList(g, l -> l.rowHeight = Limits.MIN_ROW_HEIGHT - 1));
        rejected("mygui.validation.list_row_height", g -> asList(g, l -> l.rowHeight = Limits.MAX_ROW_HEIGHT + 1));
        rejected("mygui.validation.list_row_height", g -> asList(g, l -> l.rowHeight = null));
        rejected("mygui.validation.list_source", g -> asList(g, l -> l.source = null));
        rejected("mygui.validation.list_source", g -> asList(g, l -> l.source = " "));
        rejected("mygui.validation.list_source", g -> asList(g, l -> l.source = "Bad Id"));

        GuiDefinition known = gui();
        asList(known, none);
        assertEquals(List.of(), GuiValidator.validate(known, new ValidationContext(null, null, null, null, "src"::equals, null, null)));
        assertEquals(List.of("mygui.validation.list_source"), GuiValidator.validate(known, new ValidationContext(null, null, null, null, "other"::equals, null, null)).stream().map(ValidationIssue::key).toList());
    }

    @Test
    void listSourceIssueNeverNamesNull() {
        // A missing source has no name to show: String.valueOf(null) used to send the literal "null" as the argument.
        for (String source : new String[]{null, "Bad Id"}) {
            GuiDefinition g = gui();
            asList(g, l -> l.source = source);
            ValidationIssue issue = GuiValidator.validate(g, null, null).stream()
                    .filter(i -> "mygui.validation.list_source".equals(i.key())).findFirst().orElseThrow();
            assertEquals(source == null ? "" : source, issue.args()[0]);
        }
    }

    private static void asList(GuiDefinition g, Consumer<Element.ListConfig> change) {
        first(g).type = ElementType.SCROLL;
        first(g).list = new Element.ListConfig("src", 5, 12);
        change.accept(first(g).list);
    }

    @Test
    void everyStyleColorIsChecked() {
        List<Consumer<Element>> fields = List.of(e -> e.style.color = BAD_COLOR, e -> e.style.hoverColor = BAD_COLOR, e -> e.style.textColor = BAD_COLOR,
                e -> e.style.hoverTextColor = BAD_COLOR, e -> e.style.border = BAD_COLOR, e -> e.style.color2 = BAD_COLOR);
        for (Consumer<Element> field : fields) rejected("mygui.validation.color", g -> field.accept(first(g)));
        accepted(g -> first(g).style = null);
    }

    @Test
    void otherStyleFields() {
        for (String fit : new String[]{"stretch", "contain", "cover"}) accepted(g -> first(g).style.fit = fit);
        rejected("mygui.validation.fit", g -> first(g).style.fit = "nope");
        accepted(g -> first(g).style.icon = HASH);
        rejected("mygui.validation.texture", g -> first(g).style.icon = "abc");
        accepted(g -> first(g).style.skin = Skins.FLAT);
        rejected("mygui.validation.skin", g -> first(g).style.skin = "nope");
        accepted(g -> first(g).style.scale = 1);
        accepted(g -> first(g).style.scale = 2);
        rejected("mygui.validation.scale", g -> first(g).style.scale = 3);
        rejected("mygui.validation.scale", g -> first(g).style.scale = 0);
        for (String align : new String[]{"left", "center", "right"}) accepted(g -> first(g).style.align = align);
        rejected("mygui.validation.align", g -> first(g).style.align = "nope");
    }

    @Test
    void itemsAndSounds() {
        rejected("mygui.validation.item", g -> first(g).type = ElementType.ITEM);
        accepted(g -> {
            first(g).type = ElementType.ITEM;
            first(g).item = "minecraft:stone";
        });
        rejected("mygui.validation.item", g -> first(g).item = "minecraft:stone");
        accepted(g -> first(g).hoverSound = "minecraft:a.b");
        accepted(g -> first(g).clickSound = "minecraft:a.b");
        rejected("mygui.validation.sound", g -> first(g).hoverSound = "Bad Sound");
        rejected("mygui.validation.sound", g -> first(g).clickSound = "Bad Sound");
    }

    @Test
    void animationLimits() {
        Consumer<GuiDefinition> fade = g -> {
            first(g).anim = new Anim();
            first(g).anim.preset = "fade";
        };
        accepted(fade);
        accepted(fade.andThen(g -> first(g).anim.duration = 0));
        accepted(fade.andThen(g -> first(g).anim.duration = Limits.MAX_ANIM_MS));
        accepted(fade.andThen(g -> first(g).anim.delay = Limits.MAX_ANIM_MS));
        rejected("mygui.validation.anim", fade.andThen(g -> first(g).anim.duration = -1));
        rejected("mygui.validation.anim", fade.andThen(g -> first(g).anim.duration = Limits.MAX_ANIM_MS + 1));
        rejected("mygui.validation.anim", fade.andThen(g -> first(g).anim.delay = -1));
        rejected("mygui.validation.anim", fade.andThen(g -> first(g).anim.delay = Limits.MAX_ANIM_MS + 1));
        rejected("mygui.validation.anim", fade.andThen(g -> first(g).anim.preset = "nope"));
    }

    private static final Consumer<GuiDefinition> SLIDER = g -> {
        first(g).type = ElementType.SLIDER;
        first(g).min = 1.0;
        first(g).max = 11.0;
    };

    private static Consumer<GuiDefinition> reading(String command) {
        return g -> {
            Element button = new Element("b", ElementType.BUTTON, new Rect(0, 20, 10, 10));
            button.action = new Action(ActionType.RUN_PLAYER, null);
            button.action.command = command;
            g.elements.add(button);
        };
    }

    @Test
    void sliderRules() {
        accepted(g -> first(g).type = ElementType.SLIDER);
        accepted(SLIDER.andThen(g -> first(g).step = 5));
        accepted(SLIDER.andThen(g -> first(g).value = 11.0));
        rejected("mygui.validation.input_step", SLIDER.andThen(g -> first(g).step = 0));
        rejected("mygui.validation.input_step", SLIDER.andThen(g -> first(g).step = 11));
        rejected("mygui.validation.input_value", SLIDER.andThen(g -> first(g).value = 12.0));
        rejected("mygui.validation.input_bounds", SLIDER.andThen(g -> first(g).max = 3e9));
        rejected("mygui.validation.slider_range", g -> {
            first(g).type = ElementType.SLIDER;
            first(g).min = 200.0;
        });
        rejected("mygui.validation.input_type", SLIDER.andThen(g -> first(g).inputType = "integer"));
    }

    @Test
    void fieldRules() {
        Consumer<GuiDefinition> field = g -> first(g).type = ElementType.TEXT_INPUT;
        accepted(field);
        accepted(field.andThen(g -> first(g).inputType = "player"));
        accepted(field.andThen(g -> first(g).maxLength = 12));
        rejected("mygui.validation.input_type", field.andThen(g -> first(g).inputType = "regex"));
        rejected("mygui.validation.input_range_required", field.andThen(g -> first(g).inputType = "integer"));
        rejected("mygui.validation.input_length", field.andThen(g -> first(g).maxLength = 0));
        rejected("mygui.validation.input_length", field.andThen(g -> first(g).maxLength = Limits.MAX_TEXT_LENGTH + 1));
        accepted(field.andThen(g -> {
            first(g).inputType = "integer";
            first(g).min = 1.0;
            first(g).max = 64.0;
            first(g).persist = true;
        }));
        rejected("mygui.validation.input_persist", field.andThen(g -> first(g).persist = true));
        rejected("mygui.validation.input_persist", g -> first(g).persist = true);
        // A field's start value can't read another field, or itself
        rejected("mygui.validation.placeholder_unknown", field.andThen(g -> first(g).text = "{input.e}"));
    }

    @Test
    void textFieldStartValuesFollowTheirFormat() {
        Consumer<GuiDefinition> number = g -> {
            first(g).type = ElementType.TEXT_INPUT;
            first(g).inputType = "integer";
            first(g).min = 0.0;
            first(g).max = 100.0;
        };
        // An untouched field fails at click time, so the start text must already fit the format
        rejected("mygui.validation.input_value", number.andThen(g -> first(g).text = "abc"));
        rejected("mygui.validation.input_value", number.andThen(g -> first(g).text = "700"));
        rejected("mygui.validation.input_value", number.andThen(g -> first(g).text = "-5"));
        accepted(number.andThen(g -> first(g).text = ""));
        accepted(number.andThen(g -> first(g).text = "007"));
        accepted(number.andThen(g -> first(g).text = "100"));
        rejected("mygui.validation.input_step", number.andThen(g -> {
            first(g).step = 5;
            first(g).text = "7";
        }));
        accepted(number.andThen(g -> {
            first(g).step = 5;
            first(g).text = "10";
        }));

        Consumer<GuiDefinition> name = g -> {
            first(g).type = ElementType.TEXT_INPUT;
            first(g).inputType = "player";
        };
        rejected("mygui.validation.input_value", name.andThen(g -> first(g).text = "bad name!"));
        rejected("mygui.validation.input_value", name.andThen(g -> first(g).text = "x".repeat(17)));
        accepted(name.andThen(g -> first(g).text = "Alex_1"));
        accepted(name.andThen(g -> first(g).text = ""));

        Consumer<GuiDefinition> free = g -> {
            first(g).type = ElementType.TEXT_INPUT;
            first(g).maxLength = 3;
        };
        rejected("mygui.validation.input_length", free.andThen(g -> first(g).text = "toolong"));
        accepted(free.andThen(g -> first(g).text = "abc"));
        accepted(free.andThen(g -> first(g).text = ""));
        // Without a declared limit only the general text limit applies, which the field already passes
        accepted(g -> {
            first(g).type = ElementType.TEXT_INPUT;
            first(g).text = "toolong";
        });
        // An unknown format is reported once, not again for its start text
        rejected("mygui.validation.input_type", g -> {
            first(g).type = ElementType.TEXT_INPUT;
            first(g).inputType = "regex";
            first(g).text = "abc";
        });
    }

    @Test
    void commandsMayOnlyReadFixedFormats() {
        accepted(SLIDER.andThen(reading("give {input.e}")));
        accepted(SLIDER.andThen(g -> first(g).type = ElementType.TOGGLE).andThen(reading("give {input.e}")));
        accepted(g -> {
            first(g).type = ElementType.TEXT_INPUT;
            first(g).inputType = "player";
            reading("give {input.e}").accept(g);
        });
        rejected("mygui.validation.input_text_in_command", g -> {
            first(g).type = ElementType.TEXT_INPUT;
            reading("give {input.e}").accept(g);
        });
        rejected("mygui.validation.input_unknown", reading("give {input.e}"));
        rejected("mygui.validation.input_unknown", reading("give {input.nothing}"));
        // Both the broken text and, where it names one, the missing field are reported
        assertEquals(List.of("mygui.validation.input_unknown"), keys(SLIDER.andThen(reading("give {input.e"))));
    }

    @Test
    void commandPlaceholdersAreChecked() {
        String unknown = "mygui.validation.placeholder_unknown";
        // Commands only fill %player%, {input.x} and (in a list) {row.name}/{row.rank}, so any other
        // placeholder would run as literal text instead of being reported on save like in a label
        rejected(unknown, reading("give {bogus}"));
        rejected(unknown, reading("give a").andThen(g -> g.elements.getLast().action.more = List.of("give {bogus}")));
        rejected(unknown, reading("give {online}"));
        rejected(unknown, g -> {
            Element button = new Element("b", ElementType.BUTTON, new Rect(0, 20, 10, 10));
            button.action = new Action(ActionType.RUN_CONSOLE, null);
            button.action.command = "give {bogus}";
            button.action.permission = "a.b";
            g.elements.add(button);
        });
        ValidationContext denied = new ValidationContext(null, null, () -> true, p -> false, null, null, null);
        GuiDefinition deniedCommand = gui();
        reading("give {papi:secret_thing}").accept(deniedCommand);
        assertEquals(List.of("mygui.validation.papi_not_allowed"),
                GuiValidator.validate(deniedCommand, denied).stream().map(ValidationIssue::key).toList());
        GuiDefinition deniedChain = gui();
        reading("give a").andThen(g -> g.elements.getLast().action.more = List.of("give {papi:secret_thing}")).accept(deniedChain);
        assertEquals(List.of("mygui.validation.papi_not_allowed"),
                GuiValidator.validate(deniedChain, denied).stream().map(ValidationIssue::key).toList());
        // Even an allowed papi value never fills in a command, so it is reported too
        GuiDefinition allowedCommand = gui();
        reading("give {papi:secret_thing}").accept(allowedCommand);
        assertEquals(List.of(unknown),
                GuiValidator.validate(allowedCommand, new ValidationContext(null, null, () -> true, p -> true, null, null, null))
                        .stream().map(ValidationIssue::key).toList());
        accepted(reading("give %player% diamond"));
        accepted(rowButton("give {row.name}"));
        accepted(rowButton("give {row.name}").andThen(g -> g.elements.getLast().action.more = List.of("give %player% {row.rank}")));
        accepted(SLIDER.andThen(reading("give %player% {input.e}")));
    }

    @Test
    void aTypoGetsASuggestion() {
        ValidationIssue typo = GuiValidator.validate(withText("{onlin}"), null, null).getFirst();
        assertEquals("mygui.validation.placeholder_meant", typo.key());
        assertArrayEquals(new Object[]{"onlin", "{online}"}, typo.args());
        assertArrayEquals(new Object[]{"stat:death", "{stat:deaths}"}, GuiValidator.validate(withText("{stat:death}"), null, null).getFirst().args());
        assertEquals("mygui.validation.placeholder_unknown", GuiValidator.validate(withText("{completely_else}"), null, null).getFirst().key());
    }

    private static GuiDefinition withText(String text) {
        GuiDefinition g = gui();
        first(g).text = text;
        return g;
    }

    @Test
    void feedbackFollowsTheSameRules() {
        rejected("mygui.validation.input_unknown", reading("give a").andThen(g -> g.elements.getLast().action.feedback = "{input.nothing}"));
    }

    @Test
    void aConfirmTextChecksTheFieldsItShows() {
        accepted(SLIDER.andThen(reading("give a")).andThen(g -> g.elements.getLast().action.confirm = "Sure, {input.e}?"));
        rejected("mygui.validation.input_unknown", reading("give a").andThen(g -> g.elements.getLast().action.confirm = "{input.nothing}"));
    }

    @Test
    void confirmYesAndConfirmNoCheckTheFieldsTheyShow() {
        accepted(SLIDER.andThen(reading("give a")).andThen(g -> g.elements.getLast().action.confirmYes = "Sure, {input.e}?"));
        accepted(SLIDER.andThen(reading("give a")).andThen(g -> g.elements.getLast().action.confirmNo = "Keep {input.e}"));
        rejected("mygui.validation.input_unknown", reading("give a").andThen(g -> g.elements.getLast().action.confirmYes = "{input.nothing}"));
        rejected("mygui.validation.input_unknown", reading("give a").andThen(g -> g.elements.getLast().action.confirmNo = "{input.nothing}"));
        accepted(g -> {
            first(g).id = "amt";
            SLIDER.andThen(reading("give a")).accept(g);
            g.elements.getLast().action.confirmYes = "Sure, {input.amt}?";
            g.elements.getLast().action.confirmNo = "Keep {input.amt}";
        });
    }

    private static void setDialog(Action action, String field, String text) {
        switch (field) {
            case "confirm" -> action.confirm = text;
            case "confirmYes" -> action.confirmYes = text;
            case "confirmNo" -> action.confirmNo = text;
            case "feedback" -> action.feedback = text;
            default -> throw new IllegalArgumentException(field);
        }
    }

    private static Consumer<GuiDefinition> dialog(String field, String text) {
        return reading("give a").andThen(g -> setDialog(g.elements.getLast().action, field, text));
    }

    @Test
    void dialogAndFeedbackTextsCheckGenericPlaceholders() {
        String unknown = "mygui.validation.placeholder_unknown";
        // These texts resolve placeholders at runtime like a label, so a bogus or malformed key is reported on save
        for (String field : List.of("confirm", "confirmYes", "confirmNo", "feedback")) {
            rejected(unknown, dialog(field, "{bogus}"));
            rejected(unknown, dialog(field, "{param.BAD}"));
            accepted(dialog(field, "{online}"));
            accepted(dialog(field, "{param.ok}"));
        }
        ValidationContext papiMissing = new ValidationContext(null, null, () -> false, p -> true, null, null, null);
        ValidationContext papiDenied = new ValidationContext(null, null, () -> true, p -> false, null, null, null);
        ValidationContext extKnown = new ValidationContext(null, null, null, null, null, null, "known"::equals);
        for (String field : List.of("confirm", "confirmYes", "confirmNo", "feedback")) {
            GuiDefinition missing = gui();
            dialog(field, "{papi:secret_thing}").accept(missing);
            assertEquals(List.of("mygui.validation.papi_missing"),
                    GuiValidator.validate(missing, papiMissing).stream().map(ValidationIssue::key).toList());
            GuiDefinition denied = gui();
            dialog(field, "{papi:secret_thing}").accept(denied);
            assertEquals(List.of("mygui.validation.papi_not_allowed"),
                    GuiValidator.validate(denied, papiDenied).stream().map(ValidationIssue::key).toList());
            GuiDefinition ext = gui();
            dialog(field, "{ext:other.hp}").accept(ext);
            assertEquals(List.of("mygui.validation.ext_unknown"),
                    GuiValidator.validate(ext, extKnown).stream().map(ValidationIssue::key).toList());
        }
    }

    @Test
    void dialogAndFeedbackInputAndRowChecksStaySingle() {
        // {input.…} is already checked by inputRefs and {row.…} by rowPlaceholders, so the generic check must not add a second issue
        for (String field : List.of("confirm", "confirmYes", "confirmNo", "feedback")) {
            accepted(SLIDER.andThen(dialog(field, "{input.e}")));
            rejected("mygui.validation.input_unknown", dialog(field, "{input.nothing}"));
            rejected("mygui.validation.placeholder_row_outside", dialog(field, "{row.name}"));
        }
        accepted(rowButton("give {row.name}").andThen(g -> setDialog(g.elements.getLast().action, "confirmYes", "{row.name}")));
        // Both problems in one text are still reported, each exactly once
        assertEquals(List.of("mygui.validation.placeholder_unknown", "mygui.validation.input_unknown"),
                keys(dialog("confirmYes", "{bogus} {input.nothing}")));
        assertEquals(List.of("mygui.validation.placeholder_unknown", "mygui.validation.placeholder_row_outside"),
                keys(dialog("confirmYes", "{bogus} {row.name}")));
    }

    private static Consumer<GuiDefinition> rowButton(String command) {
        return g -> {
            Element list = new Element("s", ElementType.SCROLL, new Rect(0, 0, 50, 50));
            list.list = new Element.ListConfig("src", 5, 12);
            g.elements.add(list);
            Element button = new Element("b", ElementType.BUTTON, new Rect(0, 20, 10, 10));
            button.parent = "s";
            button.action = new Action(ActionType.RUN_PLAYER, null);
            button.action.command = command;
            g.elements.add(button);
        };
    }

    @Test
    void rowPlaceholdersOnlyFillInListCommandsAndDialogs() {
        String outside = "mygui.validation.placeholder_row_outside";
        // A standalone button has no row, so every row text in its command can never be filled and the click would silently do nothing
        rejected(outside, reading("give {row.name}"));
        rejected(outside, reading("give {row.value}"));
        rejected(outside, reading("give {row.ping}"));
        rejected(outside, reading("give {row.}"));
        rejected(outside, reading("give {row.name"));
        rejected(outside, reading("give a").andThen(g -> g.elements.getLast().action.more = List.of("give {row.rank}")));
        rejected(outside, reading("give a").andThen(g -> g.elements.getLast().action.feedback = "Hi {row.name}"));
        rejected(outside, reading("give a").andThen(g -> g.elements.getLast().action.confirm = "{row.rank}?"));
        rejected(outside, reading("give a").andThen(g -> g.elements.getLast().action.confirmYes = "{row.rank}?"));
        rejected(outside, reading("give a").andThen(g -> g.elements.getLast().action.confirmNo = "{row.rank}?"));

        GuiDefinition standalone = gui();
        reading("give {row.name}").accept(standalone);
        assertEquals("b", GuiValidator.validate(standalone, null, null).getFirst().elementId());

        // In a list template only the name and the rank fill a command, the server drops the click for anything else
        accepted(rowButton("give {row.name}"));
        accepted(rowButton("give {row.rank} {row.name}"));
        accepted(rowButton("give {row.name}").andThen(g -> g.elements.getLast().action.more = List.of("give {row.rank}")));
        rejected(outside, rowButton("give {row.value}"));
        rejected(outside, rowButton("give {row.ping}"));
        rejected(outside, rowButton("give {row.}"));
        rejected(outside, rowButton("give {row.nameX}"));
        rejected(outside, rowButton("give {row.name}").andThen(g -> g.elements.getLast().action.more = List.of("give {row.value}")));
        rejected(outside, rowButton("give {row.value}").andThen(g -> {
            g.elements.getLast().action.type = ActionType.RUN_CONSOLE;
            g.elements.getLast().action.permission = "a.b";
        }));

        // Dialog texts only show a row value, so inside a list any row field is fine there
        accepted(rowButton("give {row.name}").andThen(g -> g.elements.getLast().action.feedback = "Hi {row.name}, {row.value}"));
        accepted(rowButton("give {row.rank}").andThen(g -> g.elements.getLast().action.confirm = "Give to {row.name}?"));
        accepted(rowButton("give {row.name}").andThen(g -> g.elements.getLast().action.confirmYes = "Give to {row.name}?"));
        accepted(rowButton("give {row.name}").andThen(g -> g.elements.getLast().action.confirmNo = "Keep {row.value}"));
    }

    @Test
    void aFieldInsideAListHasNoSingleValue() {
        rejected("mygui.validation.input_in_list", SLIDER.andThen(g -> {
            Element list = new Element("list", ElementType.SCROLL, new Rect(0, 40, 50, 50));
            list.list = new Element.ListConfig("online", 5, 12);
            g.elements.add(list);
            first(g).parent = "list";
            reading("give {input.e}").accept(g);
        }));
    }

    @Test
    void oneButtonReadsALimitedNumberOfFields() {
        Consumer<GuiDefinition> many = g -> {
            StringBuilder command = new StringBuilder("give");
            for (int i = 0; i <= Limits.MAX_INPUTS_PER_ACTION; i++) {
                Element s = new Element("s" + i, ElementType.SLIDER, new Rect(20, 0, 10, 10));
                g.elements.add(s);
                command.append(" {input.s").append(i).append('}');
            }
            reading(command.toString()).accept(g);
        };
        rejected("mygui.validation.input_too_many", many);
    }

    @Test
    void textsCanShowFieldsButTitlesAndHintsCannot() {
        accepted(SLIDER.andThen(g -> first(g).tooltip = "{input.e}"));
        accepted(SLIDER.andThen(g -> g.elements.add(labelWith("Amount: {input.e}"))));
        rejected("mygui.validation.input_unknown", g -> g.elements.add(labelWith("{input.nothing}")));
        rejected("mygui.validation.placeholder_unknown", SLIDER.andThen(g -> g.title = "{input.e}"));
        rejected("mygui.validation.placeholder_unknown", SLIDER.andThen(g -> first(g).placeholder = "{input.e}"));
    }

    private static Element labelWith(String text) {
        Element label = new Element("l", ElementType.LABEL, new Rect(0, 60, 10, 10));
        label.text = text;
        return label;
    }

    @Test
    void sliderGroupAndPlayerRights() {
        accepted(g -> {
            first(g).min = 1.0;
            first(g).max = 2.0;
        });
        rejected("mygui.validation.slider_range", g -> {
            first(g).min = 2.0;
            first(g).max = 2.0;
        });
        rejected("mygui.validation.slider_range", g -> {
            first(g).min = 3.0;
            first(g).max = 2.0;
        });
        accepted(g -> first(g).group = "g1");
        rejected("mygui.validation.group", g -> first(g).group = "Bad Id");
        accepted(g -> first(g).playerEditable = new ArrayList<>(List.of("style.color")));
        rejected("mygui.validation.player_editable", g -> first(g).playerEditable = new ArrayList<>(List.of("action.command")));
    }

    private static Consumer<GuiDefinition> action(ActionType type, Consumer<Action> change) {
        return g -> {
            first(g).action = new Action(type, null);
            change.accept(first(g).action);
        };
    }

    @Test
    void actionCommonFields() {
        rejected("mygui.validation.action_type", action(ActionType.CLOSE, a -> a.type = null));
        accepted(action(ActionType.CLOSE, a -> a.confirm = "x".repeat(Limits.MAX_TEXT_LENGTH)));
        rejected("mygui.validation.text_length", action(ActionType.CLOSE, a -> a.confirm = "x".repeat(Limits.MAX_TEXT_LENGTH + 1)));
        accepted(action(ActionType.CLOSE, a -> a.feedback = "x".repeat(Limits.MAX_TEXT_LENGTH)));
        rejected("mygui.validation.text_length", action(ActionType.CLOSE, a -> a.feedback = "x".repeat(Limits.MAX_TEXT_LENGTH + 1)));
        accepted(action(ActionType.CLOSE, a -> a.cooldown = 0));
        accepted(action(ActionType.CLOSE, a -> a.cooldown = Limits.MAX_COOLDOWN_SECONDS));
        rejected("mygui.validation.cooldown", action(ActionType.CLOSE, a -> a.cooldown = -1));
        rejected("mygui.validation.cooldown", action(ActionType.CLOSE, a -> a.cooldown = Limits.MAX_COOLDOWN_SECONDS + 1));
        for (String ok : new String[]{null, " ", "normal", "disabled", "HIDDEN "}) accepted(action(ActionType.CLOSE, a -> a.whenDenied = ok));
        rejected("mygui.validation.when_denied", action(ActionType.CLOSE, a -> a.whenDenied = "nope"));
        accepted(action(ActionType.CLOSE, a -> a.permission = null));
        accepted(action(ActionType.CLOSE, a -> a.permission = " "));
        accepted(action(ActionType.CLOSE, a -> a.permission = "shop.vip"));
        rejected("mygui.validation.permission", action(ActionType.CLOSE, a -> a.permission = "BAD NODE!!"));
    }

    @Test
    void linkAndOpenGuiTargets() {
        accepted(action(ActionType.OPEN_URL, a -> a.url = "https://example.com"));
        rejected("mygui.validation.url", action(ActionType.OPEN_URL, a -> a.url = "file:///x"));
        for (String bad : new String[]{"https://example.com:0/", "https://example.com:65536/", "https://example.com:99999/"})
            rejected("mygui.validation.url", action(ActionType.OPEN_URL, a -> a.url = bad));
        accepted(action(ActionType.OPEN_URL, a -> a.url = "https://example.com:65535/"));
        accepted(action(ActionType.OPEN_URL, a -> {
            a.url = "https://example.com";
            a.permission = "shop.vip";
        }));
        accepted(action(ActionType.OPEN_URL, a -> {
            a.url = "https://example.com";
            a.permission = " ";
        }));
        rejected("mygui.validation.permission", action(ActionType.OPEN_URL, a -> {
            a.url = "https://example.com";
            a.permission = "A.* BAD";
        }));
        accepted(action(ActionType.OPEN_GUI, a -> a.ref = "other"));
        rejected("mygui.validation.action_ref", action(ActionType.OPEN_GUI, a -> a.ref = "Bad Id"));
        accepted(action(ActionType.OPEN_GUI, a -> {
            a.ref = "other";
            a.permission = null;
        }));
        accepted(action(ActionType.OPEN_GUI, a -> {
            a.ref = "other";
            a.permission = " ";
        }));
        accepted(action(ActionType.OPEN_GUI, a -> {
            a.ref = "other";
            a.permission = "shop.vip";
        }));
        rejected("mygui.validation.permission", action(ActionType.OPEN_GUI, a -> {
            a.ref = "other";
            a.permission = "BAD NODE!!";
        }));

        GuiDefinition g = gui();
        action(ActionType.OPEN_GUI, a -> a.ref = "other").accept(g);
        assertEquals(List.of(), GuiValidator.validate(g, null, "other"::equals));
        assertEquals(List.of("mygui.validation.gui_missing"), GuiValidator.validate(g, null, "x"::equals).stream().map(ValidationIssue::key).toList());
    }

    @Test
    void runActionsNeedExactlyOneOfCommandAndTemplate() {
        rejected("mygui.validation.action_ref", action(ActionType.RUN_PLAYER, a -> {}));
        rejected("mygui.validation.action_ref", action(ActionType.RUN_PLAYER, a -> a.command = " "));
        rejected("mygui.validation.command_one", action(ActionType.RUN_PLAYER, a -> {
            a.ref = "tpl";
            a.command = "warp";
        }));
        accepted(action(ActionType.RUN_PLAYER, a -> a.ref = "tpl"));
        accepted(action(ActionType.RUN_PLAYER, a -> a.command = "warp"));
        rejected("mygui.validation.action_ref", action(ActionType.RUN_PLAYER, a -> a.ref = "Bad Id"));
        rejected("mygui.validation.chain_template", action(ActionType.RUN_PLAYER, a -> {
            a.ref = "tpl";
            a.more = List.of("warp");
        }));

        GuiDefinition g = gui();
        action(ActionType.RUN_PLAYER, a -> a.ref = "tpl").accept(g);
        assertEquals(List.of(), GuiValidator.validate(g, "tpl"::equals, null));
        assertEquals(List.of("mygui.validation.action_missing"), GuiValidator.validate(g, "x"::equals, null).stream().map(ValidationIssue::key).toList());
    }

    @Test
    void chainLimits() {
        accepted(action(ActionType.RUN_PLAYER, a -> {
            a.command = "warp";
            a.more = java.util.Collections.nCopies(Limits.MAX_CHAIN_COMMANDS - 1, "warp");
        }));
        rejected("mygui.validation.chain_length", action(ActionType.RUN_PLAYER, a -> {
            a.command = "warp";
            a.more = java.util.Collections.nCopies(Limits.MAX_CHAIN_COMMANDS, "warp");
        }));
        rejected("mygui.validation.command", action(ActionType.RUN_PLAYER, a -> a.command = "x".repeat(Limits.MAX_COMMAND_LENGTH + 1)));
        accepted(action(ActionType.RUN_PLAYER, a -> a.command = "x".repeat(Limits.MAX_COMMAND_LENGTH)));
        rejected("mygui.validation.command", action(ActionType.RUN_PLAYER, a -> {
            a.command = "warp";
            a.more = List.of("a\nb");
        }));
    }

    @Test
    void consoleCommandsNeedAPermission() {
        rejected("mygui.validation.permission_required", action(ActionType.RUN_CONSOLE, a -> a.command = "warp"));
        rejected("mygui.validation.permission_required", action(ActionType.RUN_CONSOLE, a -> {
            a.command = "warp";
            a.permission = " ";
        }));
        accepted(action(ActionType.RUN_CONSOLE, a -> {
            a.command = "warp";
            a.permission = "a.b";
        }));
        // A template brings its own rules from actions.yml
        accepted(action(ActionType.RUN_CONSOLE, a -> a.ref = "tpl"));
        accepted(action(ActionType.RUN_PLAYER, a -> {
            a.command = "warp";
            a.permission = " A.B ";
        }));
        rejected("mygui.validation.permission", action(ActionType.RUN_PLAYER, a -> {
            a.command = "warp";
            a.permission = "a.*";
        }));
    }
}
