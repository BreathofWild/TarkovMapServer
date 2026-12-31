package com.tarkovmap.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 解析塔科夫游戏内截图文件名中的世界坐标与视角四元数。
 * 示例: 2026-08-30[17-30]_388.36, 2.64, -114.48_0.00027, 0.98771, -0.00171, 0.15626_8.60 (0).png
 */
@Service
public class ScreenshotParser {

    private static final Pattern COORDS = Pattern.compile(
            "_\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)"
                    + "_\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)"
                    + "\\s*,\\s*(-?\\d+(?:\\.\\d+)?)(?:_|\\s|$)");

    private static final Pattern TIMESTAMP = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2}\\[\\d{2}-\\d{2}\\])");

    /** 文件名是否带坐标（供截图目录自动识别校验用）。 */
    public static boolean looksLikeScreenshot(String filename) {
        return filename != null && COORDS.matcher(filename).find();
    }

    public GameCoords parse(String filename) {
        if (filename == null || filename.isBlank()) {
            return null;
        }
        String text = filename.trim().replaceFirst("^.*[\\\\/]", "");
        Matcher m = COORDS.matcher(text);
        if (!m.find()) {
            return null;
        }
        try {
            double x = Double.parseDouble(m.group(1));
            double y = Double.parseDouble(m.group(2));
            double z = Double.parseDouble(m.group(3));
            double qx = Double.parseDouble(m.group(4));
            double qy = Double.parseDouble(m.group(5));
            double qz = Double.parseDouble(m.group(6));
            double qw = Double.parseDouble(m.group(7));
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                return null;
            }
            // Unity ZXY 欧拉序 yaw
            double heading = Math.toDegrees(Math.atan2(2 * (qw * qy + qx * qz), 1 - 2 * (qy * qy + qz * qz)));
            Matcher ts = TIMESTAMP.matcher(text);
            String timestamp = ts.find() ? ts.group(1) : "";
            return new GameCoords(x, y, z, qx, qy, qz, qw, heading, timestamp, text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public record GameCoords(double x, double y, double z,
                             double qx, double qy, double qz, double qw,
                             double heading, String timestamp, String filename) {
    }
}
