package com.tarkovmap.service;

import com.tarkovmap.config.ConfigService;
import com.tarkovmap.config.TarkovProperties;
import com.tarkovmap.service.LocateService.LocateResult;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 监听塔科夫游戏截图目录，自动解析最新截图文件名并定位。
 * 只读取文件名，不读取图片内容。
 */
@Service
public class ScreenshotWatcher {

    private static final Logger log = LoggerFactory.getLogger(ScreenshotWatcher.class);

    private final TarkovProperties props;
    private final LocateService locateService;
    private final ConfigService config;

    private ScheduledExecutorService executor;
    private volatile LocateResult latest;
    private volatile long latestPositionTime;
    private volatile String latestFileName;
    private volatile String contextMapId;
    private volatile FileTime lastDirTime;
    private final AtomicBoolean scanning = new AtomicBoolean(false);

    public ScreenshotWatcher(TarkovProperties props, LocateService locateService, ConfigService config) {
        this.props = props;
        this.locateService = locateService;
        this.config = config;
    }

    @PostConstruct
    void start() {
        if (!props.getWatch().isEnabled()) {
            log.info("screenshot watcher disabled");
            return;
        }
        Path dir = dir();
        if (dir == null) {
            log.warn("screenshot dir not found: {} (watcher idle)", props.getScreenshotsDir());
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "screenshot-watcher");
            t.setDaemon(true);
            return t;
        });
        long period = Math.max(500, props.getWatch().getPollMs());
        executor.scheduleWithFixedDelay(this::safeScan, 1, period, TimeUnit.MILLISECONDS);
        log.info("watching screenshots dir: {}", dir);
    }

    @PreDestroy
    void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    /** 截图目录变更后重启监听。 */
    public synchronized void restart() {
        stop();
        lastDirTime = null;
        start();
    }

    public Optional<LocateResult> latest() {
        return Optional.ofNullable(latest);
    }

    public long getLatestPositionTime() {
        return latestPositionTime;
    }

    public String getLatestFileName() {
        return latestFileName;
    }

    /** 手动定位成功后同步上下文地图，自动定位优先沿用（地图粘滞，避免重叠区域来回跳）。 */
    public void setContextMapId(String mapId) {
        if (mapId != null && !mapId.isBlank()) {
            contextMapId = mapId;
        }
    }

    /** 立即扫描一次截图目录（供前端手动触发）。 */
    public Optional<LocateResult> scanNow() {
        safeScan();
        return latest();
    }

    private void safeScan() {
        if (!scanning.compareAndSet(false, true)) {
            return;
        }
        try {
            scan();
        } catch (Exception e) {
            log.debug("screenshot scan failed: {}", e.toString());
        } finally {
            scanning.set(false);
        }
    }

    private void scan() {
        Path dir = dir();
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        FileTime dirTime;
        try {
            dirTime = Files.getLastModifiedTime(dir);
        } catch (Exception e) {
            return;
        }
        if (dirTime.equals(lastDirTime)) {
            return; // 目录无变化
        }
        lastDirTime = dirTime;

        Path newest = null;
        FileTime newestTime = null;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.png")) {
            for (Path p : stream) {
                FileTime t;
                try {
                    t = Files.getLastModifiedTime(p);
                } catch (Exception e) {
                    continue;
                }
                if (newestTime == null || t.compareTo(newestTime) > 0) {
                    newestTime = t;
                    newest = p;
                }
            }
        } catch (Exception e) {
            return;
        }
        if (newest == null) {
            return;
        }
        String name = newest.getFileName().toString();
        if (name.equals(latestFileName)) {
            return;
        }
        LocateResult result = locateService.locate(name, contextMapId);
        if (!result.ok) {
            return; // 菜单截图等无坐标文件，忽略
        }
        latest = result;
        latestFileName = name;
        latestPositionTime = System.currentTimeMillis();
        contextMapId = result.mapId;
        log.info("auto-located: {} -> {} floor {} ({}, {})",
                name, result.mapName, result.floor, result.svgX, result.svgY);

        if (props.getWatch().isAutoDelete()) {
            try {
                Files.deleteIfExists(newest);
            } catch (Exception e) {
                log.debug("delete screenshot failed: {}", e.toString());
            }
        }
    }

    private Path dir() {
        String configured = config.getScreenshotsDir();
        if (configured == null || configured.isBlank()) {
            return null;
        }
        return Paths.get(configured.replaceFirst("^~", System.getProperty("user.home")));
    }
}
