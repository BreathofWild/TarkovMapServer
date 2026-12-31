package com.tarkovmap.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tarkovmap.model.MapData;
import jakarta.annotation.PostConstruct;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class MapRegistry {

    private static final Logger log = LoggerFactory.getLogger(MapRegistry.class);

    private final ObjectMapper mapper = new ObjectMapper();
    private Map<String, MapData> byId = Collections.emptyMap();
    private List<MapData> all = Collections.emptyList();

    @PostConstruct
    void load() throws Exception {
        // 优先读取项目根 data/maps.json（便于更新数据后仅重启服务）
        java.nio.file.Path external = java.nio.file.Paths.get("data", "maps.json");
        InputStream in = java.nio.file.Files.isRegularFile(external)
                ? java.nio.file.Files.newInputStream(external)
                : new ClassPathResource("data/maps.json").getInputStream();
        try (in) {
            List<MapData> list = mapper.readValue(in, new TypeReference<>() {});
            Map<String, MapData> map = new LinkedHashMap<>();
            for (MapData m : list) {
                map.put(m.getId(), m);
            }
            this.all = List.copyOf(list);
            this.byId = Collections.unmodifiableMap(map);
            int markers = list.stream().mapToInt(m -> m.getMarkers() == null ? 0 : m.getMarkers().size()).sum();
            long withCalib = list.stream().filter(m -> m.getCalibration() != null).count();
            log.info("loaded {} maps ({}), {} markers, {} with calibration",
                    list.size(), java.nio.file.Files.isRegularFile(external) ? external : "classpath",
                    markers, withCalib);
        }
    }

    public List<MapData> all() {
        return all;
    }

    public MapData get(String id) {
        return byId.get(id);
    }
}
