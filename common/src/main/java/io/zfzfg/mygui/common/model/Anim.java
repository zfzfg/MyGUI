package io.zfzfg.mygui.common.model;

import java.util.List;

/** How an element appears when the GUI opens. Runs once, on the player's client only. */
public class Anim {
    public static final List<String> PRESETS = List.of("fade", "slide_up", "slide_down", "slide_left", "slide_right", "scale");
    public static final int DEFAULT_DURATION = 300;

    public String preset;
    /** Milliseconds, {@code null} means {@link #DEFAULT_DURATION}. */
    public Integer duration;
    /** Milliseconds before it starts. */
    public Integer delay;
}
