package com.tarkovmap.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tarkovmap.model.PlayerState;
import jakarta.annotation.PostConstruct;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 多人联机玩家位置注册表：按 ID 记录最近一次定位结果，持久化到 data/players.json。 */
@Component
public class PlayerRegistry {

    private static final Logger log = LoggerFactory.getLogger(PlayerRegistry.class);
    private static final Path FILE = Paths.get("data", "players.json");

    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, PlayerState> players = new ConcurrentHashMap<>();

    @PostConstruct
    void load() {
        if (!Files.isRegularFile(FILE)) {
            return;
        }
        try {
            List<PlayerState> list = mapper.readValue(FILE.toFile(), new TypeReference<>() {});
            for (PlayerState p : list) {
                if (p != null && p.id != null && !p.id.isBlank()) {
                    players.put(p.id.trim(), p);
                }
            }
            log.info("players loaded: {} ({})", players.size(), FILE.toAbsolutePath());
        } catch (Exception e) {
            log.warn("players load failed ({}), starting empty", e.toString());
        }
    }

    public synchronized void upsert(PlayerState p) {
        p.updatedAt = System.currentTimeMillis();
        players.put(p.id.trim(), p);
        save();
    }

    public List<PlayerState> all() {
        List<PlayerState> out = new ArrayList<>(players.values());
        out.sort(Comparator.comparing((PlayerState p) -> p.id));
        return out;
    }

    private void save() {
        try {
            Files.createDirectories(FILE.getParent());
            mapper.writerWithDefaultPrettyPrinter().writeValue(FILE.toFile(), all());
        } catch (Exception e) {
            log.warn("players save failed: {}", e.toString());
        }
    }
}
