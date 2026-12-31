package com.tarkovmap.web;

import com.tarkovmap.service.LocateService;
import com.tarkovmap.service.LocateService.LocateResult;
import com.tarkovmap.service.ScreenshotWatcher;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/locate")
public class LocateController {

    private final LocateService locateService;
    private final ScreenshotWatcher watcher;

    public LocateController(LocateService locateService, ScreenshotWatcher watcher) {
        this.locateService = locateService;
        this.watcher = watcher;
    }

    public static class LocateRequest {
        public String filename;
        public String mapId;
    }

    @PostMapping
    public LocateResult locate(@RequestBody LocateRequest req) {
        String filename = req == null ? null : req.filename;
        LocateResult r = locateService.locate(filename, req == null ? null : req.mapId);
        if (r.ok) {
            watcher.setContextMapId(r.mapId);
        }
        return r;
    }

    @GetMapping("/latest")
    public Map<String, Object> latest() {
        Map<String, Object> out = new LinkedHashMap<>();
        Optional<LocateResult> loc = watcher.latest();
        out.put("positionTime", watcher.getLatestPositionTime());
        out.put("fileName", watcher.getLatestFileName());
        out.put("location", loc.orElse(null));
        return out;
    }

    @PostMapping("/scan")
    public Map<String, Object> scan() {
        Map<String, Object> out = new LinkedHashMap<>();
        Optional<LocateResult> loc = watcher.scanNow();
        out.put("positionTime", watcher.getLatestPositionTime());
        out.put("fileName", watcher.getLatestFileName());
        out.put("location", loc.orElse(null));
        return out;
    }
}
