package io.zfzfg.mygui.client.core;

import io.zfzfg.mygui.common.model.Anim;

/**
 * Where an appearing element is at a moment in time. Movement eases out. Opacity stays linear: eased, it is
 * nearly opaque after a fifth of the time and the fade can't be seen.
 */
public record AnimFrame(int dx, int dy, float scale, float alpha) {
    public static final AnimFrame NONE = new AnimFrame(0, 0, 1, 1);
    private static final int SLIDE = 12;

    public static AnimFrame of(Anim anim, long elapsedMs) {
        // A backwards wall-clock step must not park the element in its pre-delay phase.
        if (elapsedMs < 0) return NONE;
        if (anim == null || anim.preset == null) return NONE;
        int duration = anim.duration == null ? Anim.DEFAULT_DURATION : anim.duration;
        long running = elapsedMs - (anim.delay == null ? 0 : anim.delay);
        float t = duration <= 0 ? (running >= 0 ? 1 : 0) : Math.clamp(running / (float) duration, 0f, 1f);
        if (t >= 1) return NONE;
        float left = (1 - t) * (1 - t) * (1 - t), eased = 1 - left;
        int slide = Math.round(SLIDE * left);
        return switch (anim.preset) {
            case "slide_up" -> new AnimFrame(0, slide, 1, t);
            case "slide_down" -> new AnimFrame(0, -slide, 1, t);
            case "slide_left" -> new AnimFrame(slide, 0, 1, t);
            case "slide_right" -> new AnimFrame(-slide, 0, 1, t);
            case "scale" -> new AnimFrame(0, 0, 0.8f + 0.2f * eased, t);
            default -> new AnimFrame(0, 0, 1, t);
        };
    }
}
