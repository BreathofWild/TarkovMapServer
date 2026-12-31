package com.tarkovmap.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "tarkov")
public class TarkovProperties {

    private String screenshotsDir;
    private final Watch watch = new Watch();

    public String getScreenshotsDir() {
        return screenshotsDir;
    }

    public void setScreenshotsDir(String screenshotsDir) {
        this.screenshotsDir = screenshotsDir;
    }

    public Watch getWatch() {
        return watch;
    }

    public static class Watch {
        private boolean enabled = true;
        private boolean autoDelete = false;
        private long pollMs = 2000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isAutoDelete() {
            return autoDelete;
        }

        public void setAutoDelete(boolean autoDelete) {
            this.autoDelete = autoDelete;
        }

        public long getPollMs() {
            return pollMs;
        }

        public void setPollMs(long pollMs) {
            this.pollMs = pollMs;
        }
    }
}
