package io.zfzfg.mygui.api;

/**
 * Runs on the main thread when a {@code call} button is clicked. Long work belongs on another thread.
 * MyGUI has checked the GUI's access and the action's permission, but only the plugin knows its objects,
 * so it must check itself that this player may touch what {@link ClickContext#params()} names.
 * Only a {@code RuntimeException}, a {@code LinkageError} or a {@code StackOverflowError} thrown here
 * is caught: MyGUI logs it and the player sees a generic error. Other {@code Error}s, such as an
 * {@code AssertionError}, are not caught and propagate. For an {@link AsyncActionHandler}, the same
 * catch applies to a throw before it returns a future. A future that fails while the GUI is still
 * open and before the 30-second timeout has expired it is caught and logged for any {@code Throwable}
 * it fails with, and the player sees a generic error. If it fails after that timeout, which has
 * already been reported to the player, or while the player no longer has the GUI open, the failure
 * is dropped without logging and without a new message to the player.
 */
@FunctionalInterface
public interface ActionHandler {
    ClickResult handle(ClickContext click);
}
