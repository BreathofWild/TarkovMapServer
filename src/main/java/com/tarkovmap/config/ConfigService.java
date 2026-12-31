package com.tarkovmap.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 运行时可改配置，持久化到外部 data/config.json（优先于 env/yaml，前端可改无需重启打包）。
 */
@Component
public class ConfigService {

    private static final Logger log = LoggerFactory.getLogger(ConfigService.class);
    private static final Path FILE = Paths.get("data", "config.json");

    public static final String DEFAULT_OVERLAY_HOTKEY = "Ctrl+Alt+M";
    public static final String DEFAULT_PAGE_HOTKEY = "m";

    private final TarkovProperties props;
    private final ObjectMapper mapper = new ObjectMapper();

    private volatile String screenshotsDir;          // null -> 取 env/yaml
    private volatile String overlayHotkey = DEFAULT_OVERLAY_HOTKEY;
    private volatile String pageHotkey = DEFAULT_PAGE_HOTKEY;

    public ConfigService(TarkovProperties props) {
        this.props = props;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Data {
        public String screenshotsDir;
        public String overlayHotkey;
        public String pageHotkey;
    }

    @PostConstruct
    void load() {
        if (!Files.exists(FILE)) {
            return;
        }
        try {
            Data d = mapper.readValue(FILE.toFile(), Data.class);
            if (d.screenshotsDir != null && !d.screenshotsDir.isBlank()) {
                screenshotsDir = d.screenshotsDir.trim();
            }
            if (d.overlayHotkey != null && !d.overlayHotkey.isBlank()) {
                overlayHotkey = d.overlayHotkey.trim();
            }
            if (d.pageHotkey != null && !d.pageHotkey.isBlank()) {
                pageHotkey = d.pageHotkey.trim();
            }
            log.info("config loaded: {}", FILE.toAbsolutePath());
        } catch (Exception e) {
            log.warn("config load failed ({}), using defaults", e.toString());
        }
    }

    /** 生效的截图目录：config.json 覆盖值优先，否则 env/yaml。 */
    public String getScreenshotsDir() {
        String override = screenshotsDir;
        return (override != null && !override.isBlank()) ? override : props.getScreenshotsDir();
    }

    public boolean isScreenshotsDirOverridden() {
        String override = screenshotsDir;
        return override != null && !override.isBlank();
    }

    public String getOverlayHotkey() {
        return overlayHotkey;
    }

    public String getPageHotkey() {
        return pageHotkey;
    }

    /** 更新配置并立即落盘。返回生效的截图目录是否发生了变化。 */
    public synchronized boolean update(String dir, String overlayHk, String pageHk) {
        boolean dirChanged = false;
        if (dir != null) {
            String old = getScreenshotsDir();
            String trimmed = dir.trim();
            screenshotsDir = trimmed.isEmpty() ? null : trimmed;
            dirChanged = !java.util.Objects.equals(old, getScreenshotsDir());
        }
        if (overlayHk != null && !overlayHk.isBlank()) {
            overlayHotkey = overlayHk.trim();
        }
        if (pageHk != null && !pageHk.isBlank()) {
            pageHotkey = pageHk.trim();
        }
        save();
        return dirChanged;
    }

    private void save() {
        try {
            Data d = new Data();
            d.screenshotsDir = screenshotsDir;
            d.overlayHotkey = overlayHotkey;
            d.pageHotkey = pageHotkey;
            Files.createDirectories(FILE.getParent());
            mapper.writerWithDefaultPrettyPrinter().writeValue(FILE.toFile(), d);
        } catch (Exception e) {
            log.warn("config save failed: {}", e.toString());
        }
    }
}
