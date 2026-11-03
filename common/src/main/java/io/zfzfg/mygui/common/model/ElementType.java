package io.zfzfg.mygui.common.model;

import com.google.gson.annotations.SerializedName;

public enum ElementType {
    @SerializedName("panel") PANEL(60, 40),
    @SerializedName("label") LABEL(60, 10),
    @SerializedName("button") BUTTON(60, 20),
    @SerializedName("image") IMAGE(32, 32),
    @SerializedName("toggle") TOGGLE(60, 12),
    @SerializedName("slider") SLIDER(80, 12),
    @SerializedName("text_input") TEXT_INPUT(80, 16),
    @SerializedName("item") ITEM(16, 16),
    @SerializedName("scroll") SCROLL(100, 80),
    @SerializedName("progress") PROGRESS(80, 10);

    /** Startgröße, wenn das Element aus der Palette gezogen wird. */
    public final int defaultWidth, defaultHeight;

    ElementType(int defaultWidth, int defaultHeight) {
        this.defaultWidth = defaultWidth;
        this.defaultHeight = defaultHeight;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean hasText() {
        return this != IMAGE && this != PANEL && this != SLIDER && this != ITEM && this != SCROLL;
    }

    public boolean isClickable() {
        return this == BUTTON || this == IMAGE || this == TOGGLE || this == ITEM;
    }
}
