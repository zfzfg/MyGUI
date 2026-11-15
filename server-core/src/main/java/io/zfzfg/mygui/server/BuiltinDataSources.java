package io.zfzfg.mygui.server;

import io.zfzfg.mygui.api.DataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The lists every server has without another plugin: online players and the statistic rankings. */
final class BuiltinDataSources {
    private BuiltinDataSources() {}

    static void register(DataSourceRegistry registry, PlatformBridge platform) {
        registry.register(new DataSource() {
            @Override
            public String name() { return "online_players"; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return platform.onlinePlayers(limit);
            }
            @Override
            public List<String> columns() { return List.of("rank", "name", "value", "ping", "world"); }
        });
        registry.register(top("top_kills", "mob_kills", platform));
        registry.register(top("top_deaths", "deaths", platform));
        registry.register(top("top_play_time", "play_time", platform));
        registry.register(top("top_jumps", "jump", platform));
    }

    private static DataSource top(String name, String statistic, PlatformBridge platform) {
        return new DataSource() {
            @Override
            public String name() { return name; }
            @Override
            public List<Map<String, String>> fetch(UUID player, int limit) {
                return platform.topStatistic(statistic, limit);
            }
        };
    }
}
