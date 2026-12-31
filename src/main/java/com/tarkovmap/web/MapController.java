package com.tarkovmap.web;

import com.tarkovmap.model.MapData;
import com.tarkovmap.service.MapRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class MapController {

    private final MapRegistry registry;

    public MapController(MapRegistry registry) {
        this.registry = registry;
    }

    @GetMapping("/maps")
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (MapData m : registry.all()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", m.getId());
            item.put("name", m.getName());
            item.put("nameEn", m.getNameEn());
            item.put("raid", m.getRaid());
            item.put("floorCount", m.getFloors() == null ? 0 : m.getFloors().size());
            item.put("markerCount", m.getMarkers() == null ? 0 : m.getMarkers().size());
            item.put("locateReady", m.getCalibration() != null);
            out.add(item);
        }
        return out;
    }

    @GetMapping("/maps/{id}")
    public MapData detail(@PathVariable String id) {
        MapData m = registry.get(id);
        if (m == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "map not found");
        }
        return m;
    }
}
