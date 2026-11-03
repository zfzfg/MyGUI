package io.zfzfg.mygui.api;

/** One entry of the editor's value list. {@code sample} is what the preview shows. */
public record ValueInfo(String key, String label, String sample) {}
