package com.tarkovmap.web;

import com.tarkovmap.config.ConfigService;
import com.tarkovmap.service.ScreenshotDirDetector;
import com.tarkovmap.service.ScreenshotWatcher;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/config")
public class ConfigController {

    private final ConfigService config;
    private final ScreenshotWatcher watcher;
    private final ScreenshotDirDetector detector;

    public ConfigController(ConfigService config, ScreenshotWatcher watcher, ScreenshotDirDetector detector) {
        this.config = config;
        this.watcher = watcher;
        this.detector = detector;
    }

    @GetMapping
    public Map<String, Object> get() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("screenshotsDir", config.getScreenshotsDir());
        out.put("screenshotsDirOverridden", config.isScreenshotsDirOverridden());
        out.put("overlayHotkey", config.getOverlayHotkey());
        out.put("pageHotkey", config.getPageHotkey());
        return out;
    }

    /** 缺省字段表示不修改；screenshotsDir 传空串表示恢复默认。 */
    @PostMapping
    public Map<String, Object> post(@RequestBody Map<String, String> body) {
        Map<String, String> b = body == null ? Map.of() : body;
        boolean dirChanged = config.update(
                b.containsKey("screenshotsDir") ? b.get("screenshotsDir") : null,
                b.get("overlayHotkey"),
                b.get("pageHotkey"));
        if (dirChanged) {
            watcher.restart();
        }
        return get();
    }

    @PostMapping("/detect-screenshots")
    public Map<String, Object> detect() {
        List<ScreenshotDirDetector.Candidate> list = detector.detect();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("candidates", list);
        return out;
    }
}
