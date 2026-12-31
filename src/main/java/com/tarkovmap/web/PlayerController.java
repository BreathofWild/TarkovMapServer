package com.tarkovmap.web;

import com.tarkovmap.model.PlayerState;
import com.tarkovmap.service.PlayerRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/players")
public class PlayerController {

    private final PlayerRegistry registry;

    public PlayerController(PlayerRegistry registry) {
        this.registry = registry;
    }

    @GetMapping
    public List<PlayerState> list() {
        return registry.all();
    }

    /** 定位成功后上报自己的位置（覆盖同 ID 的旧记录）。 */
    @PostMapping("/locate")
    public Map<String, Object> report(@RequestBody PlayerState p) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (p == null || p.id == null || p.id.isBlank()
                || p.mapId == null || p.mapId.isBlank()
                || p.x == null || p.y == null || p.floor == null || p.floor.isBlank()) {
            out.put("ok", false);
            out.put("message", "缺少 id/mapId/floor/x/y");
            return out;
        }
        registry.upsert(p);
        out.put("ok", true);
        return out;
    }
}
