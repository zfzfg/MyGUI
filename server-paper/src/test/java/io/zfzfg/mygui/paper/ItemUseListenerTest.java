package io.zfzfg.mygui.paper;

import org.bukkit.block.BlockFace;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** An air click is cancelled before any plugin runs. The handler must still be called. */
class ItemUseListenerTest {

    @Test
    void airClickReachesTheItemHandler() throws Exception {
        EventHandler note = MyGuiPlugin.class.getDeclaredMethod("onUseItem", PlayerInteractEvent.class).getAnnotation(EventHandler.class);
        PlayerInteractEvent air = new PlayerInteractEvent(null, Action.RIGHT_CLICK_AIR, null, null, BlockFace.UP, EquipmentSlot.HAND);
        AtomicBoolean called = new AtomicBoolean();
        EventExecutor executor = (listener, event) -> called.set(true);
        new RegisteredListener(new Listener() {}, executor, note.priority(), null, note.ignoreCancelled()).callEvent(air);

        assertTrue(air.useInteractedBlock() == Event.Result.DENY, "Paper marks an air click cancelled because there is no block");
        assertTrue(air.isCancelled(), "RegisteredListener skips ignoreCancelled handlers when this is true");
        assertTrue(called.get(), "ignoreCancelled would drop the click before the GUI can open");
    }
}
