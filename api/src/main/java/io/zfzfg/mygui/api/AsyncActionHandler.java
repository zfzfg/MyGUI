package io.zfzfg.mygui.api;

import java.util.concurrent.CompletableFuture;

/**
 * For work that takes longer than a tick. Starts on the main thread like {@link ActionHandler}, and the future may complete on any thread.
 * Until then the button is greyed out and a second click is refused. After {@code 30} seconds the player is told it failed and a later answer is dropped.
 * The answer is also dropped when the player closed the GUI meanwhile, so don't rely on it to finish the work.
 */
@FunctionalInterface
public interface AsyncActionHandler {
    CompletableFuture<ClickResult> handle(ClickContext click);
}
