package io.zfzfg.mygui.api;

/**
 * One entry of the editor's value list. {@code sample} is what the preview shows.
 *
 * @param key    the bare key ({@code clicks}) or the full own form ({@code ext:<namespace>.clicks}).
 *               A bare key is offered as {@code ext:<namespace>.<key>}. Entries with a null key, a foreign
 *               namespace or bad syntax are silently left out of the catalog.
 * @param label  what the editor shows. Null falls back to the full key, such as {@code ext:demo.clicks}.
 * @param sample what the preview shows. Null is omitted, so no sample is sent for this value.
 */
public record ValueInfo(String key, String label, String sample) {}
