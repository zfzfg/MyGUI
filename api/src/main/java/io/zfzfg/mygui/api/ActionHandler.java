package io.zfzfg.mygui.api;

/**
 * Runs on the main thread when a {@code call} button is clicked. Long work belongs on another thread.
 * MyGUI has checked the GUI's access and the action's permission, but only the plugin knows its objects,
 * so it must check itself that this player may touch what {@link ClickContext#params()} names.
 */
@FunctionalInterface
public interface ActionHandler {
    ClickResult handle(ClickContext click);
}
