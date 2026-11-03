package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.ActionHandler;
import io.zfzfg.mygui.api.ActionInfo;
import io.zfzfg.mygui.api.AsyncActionHandler;
import io.zfzfg.mygui.api.DataSource;
import io.zfzfg.mygui.api.GuiExtension;
import io.zfzfg.mygui.api.InstallResult;
import io.zfzfg.mygui.api.MyGuiApi;
import io.zfzfg.mygui.api.OpenResult;
import io.zfzfg.mygui.api.ValueSource;
import io.zfzfg.mygui.common.Ids;
import io.zfzfg.mygui.common.Limits;

import io.zfzfg.mygui.server.storage.TextureStore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

/** {@link MyGuiApi} on top of the core. Plugins can call it from anywhere, so every entry checks the thread. */
final class ServerApi implements MyGuiApi {
    private final MyGuiServer core;
    private final PlatformBridge platform;
    private final ExtensionRegistry registry;

    ServerApi(MyGuiServer core, PlatformBridge platform, ExtensionRegistry registry) {
        this.core = core;
        this.platform = platform;
        this.registry = registry;
    }

    private void mainThread() {
        if (!platform.isMainThread()) throw new IllegalStateException("MyGUI API called off the main thread");
    }

    @Override
    public int apiVersion() {
        return API_VERSION;
    }

    @Override
    public GuiExtension register(String owner, String namespace) {
        mainThread();
        return new Handle(registry.register(owner, namespace));
    }

    @Override
    public boolean hasMod(UUID player) {
        mainThread();
        return core.hasMod(player);
    }

    @Override
    public OpenResult open(UUID player, String guiId, Map<String, String> params) {
        mainThread();
        Map<String, String> checked = MyGuiServer.checkedParams(params);
        // The caller decides what to tell a player without the mod, so no chat message from here
        if (!core.hasMod(player)) return OpenResult.NO_MOD;
        return core.openGui(player, guiId, true, checked);
    }

    @Override
    public void close(UUID player) {
        mainThread();
        core.closeGui(player);
    }

    @Override
    public void refresh(UUID player) {
        mainThread();
        core.markRefresh(player);
    }

    @Override
    public void refreshGui(String guiId) {
        mainThread();
        core.markRefreshGui(guiId);
    }

    @Override
    public void toast(UUID player, String text) {
        mainThread();
        core.pluginToast(player, text);
    }

    private final class Handle implements GuiExtension {
        private final ExtensionRegistry.Extension extension;

        Handle(ExtensionRegistry.Extension extension) {
            this.extension = extension;
        }

        private void usable() {
            mainThread();
            if (!extension.active()) throw new IllegalStateException("Extension " + extension.namespace() + " was closed or replaced");
        }

        @Override
        public String namespace() {
            return extension.namespace();
        }

        @Override
        public void action(String id, ActionInfo info, ActionHandler handler) {
            usable();
            registry.addAction(extension, id, info, handler);
        }

        @Override
        public void asyncAction(String id, ActionInfo info, AsyncActionHandler handler) {
            usable();
            registry.addAction(extension, id, info, handler);
        }

        @Override
        public void values(ValueSource source) {
            usable();
            registry.setValues(extension, source);
        }

        @Override
        public void list(DataSource source) {
            usable();
            registry.addList(extension, source);
        }

        @Override
        public String texture(byte[] png) {
            usable();
            try {
                return core.textures().store(png);
            } catch (TextureStore.RejectedException e) {
                throw new IllegalArgumentException("PNG rejected: " + e.key, e);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void fragment(String name, String json) {
            usable();
            if (!Ids.isValid(name)) throw new IllegalArgumentException("Invalid fragment name: " + name);
            if (json == null || json.getBytes(StandardCharsets.UTF_8).length > Limits.MAX_GUI_JSON_BYTES) throw new IllegalArgumentException("Fragment " + name + " is missing or too large");
            extension.fragments().put(name, json);
        }

        @Override
        /**
         * Register actions, values and lists first and install last: validation needs the {@code call} handlers and
         * {@code ext} values to exist at this moment. Links to other GUIs of the same namespace may still be missing.
         */
        public InstallResult installGui(String json, String pluginVersion) {
            usable();
            return core.installGui(extension.owner(), extension.namespace(), json, pluginVersion, extension.fragments());
        }

        @Override
        public void close() {
            mainThread();
            registry.remove(extension);
        }
    }
}
