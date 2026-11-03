package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.DataSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry for available list data sources.
 */
public final class DataSourceRegistry {
    private final Map<String, DataSource> sources = new ConcurrentHashMap<>();

    public void register(DataSource source) {
        if (source != null && source.name() != null) {
            sources.put(source.name(), source);
        }
    }

    public void unregister(String name) {
        if (name != null) sources.remove(name);
    }

    public Optional<DataSource> get(String name) {
        if (name == null) return Optional.empty();
        return Optional.ofNullable(sources.get(name));
    }

    public boolean has(String name) {
        return name != null && sources.containsKey(name);
    }

    public List<String> names() {
        List<String> list = new ArrayList<>(sources.keySet());
        Collections.sort(list);
        return list;
    }
}
