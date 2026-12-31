package com.tarkovmap.service;

import com.tarkovmap.model.Calibration;
import com.tarkovmap.model.MapData;
import com.tarkovmap.service.ScreenshotParser.GameCoords;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 世界坐标 -> 地图像素坐标变换、楼层判定与地图自动识别。
 * 变换/楼层算法与 eftarkov.com interactive-map.js 保持一致（个人本地复现）。
 */
@Service
public class LocateService {

    private final MapRegistry registry;
    private final ScreenshotParser parser;

    public LocateService(MapRegistry registry, ScreenshotParser parser) {
        this.registry = registry;
        this.parser = parser;
    }

    public LocateResult locate(String filename, String preferredMapId) {
        GameCoords coords = parser.parse(filename);
        if (coords == null) {
            return LocateResult.error("没有识别到截图坐标，请粘贴完整的游戏截图文件名（需使用游戏内 PrtSc 截图）");
        }
        List<Candidate> candidates = new ArrayList<>();
        Candidate preferred = null;
        for (MapData map : registry.all()) {
            Calibration calib = map.getCalibration();
            if (calib == null || map.getFloors() == null || map.getFloors().isEmpty()) {
                continue;
            }
            MapData.Floor floor = pickFloor(map, coords);
            if (floor == null || floor.getWidth() == null || floor.getHeight() == null) {
                continue;
            }
            SvgPoint p = worldToMap(calib, coords.x(), coords.z());
            double w = floor.getWidth();
            double h = floor.getHeight();
            double u = p.x() / w;
            double v = p.y() / h;
            double margin = Math.min(Math.min(u, 1 - u), Math.min(v, 1 - v));
            if (margin < -0.005) {
                continue; // 超出该地图范围
            }
            double areaWorld = Math.abs(determinant(calib)) * w * h;
            if (!(areaWorld > 0)) {
                areaWorld = 1;
            }
            double score = (margin * margin) / areaWorld;
            Candidate c = new Candidate(map, floor, p.x(), p.y(), margin, score);
            candidates.add(c);
            if (map.getId().equals(preferredMapId)) {
                preferred = c;
            }
        }
        if (candidates.isEmpty()) {
            return LocateResult.error("坐标已识别（" + fmt(coords.x()) + ", " + fmt(coords.y()) + ", " + fmt(coords.z())
                    + "），但不在任何已接入地图范围内，请确认截图所属地图");
        }
        // 不同地图的世界坐标矩形存在天然重叠，优先使用调用方指定的地图（与手动选图语义一致）
        Candidate best;
        String message;
        if (preferred != null) {
            best = preferred;
            message = "定位成功";
        } else {
            candidates.sort(Comparator.comparingDouble((Candidate c) -> c.score).reversed());
            best = candidates.get(0);
            message = preferredMapId != null && !preferredMapId.isBlank()
                    ? "坐标不在当前地图范围，已自动识别为「" + best.map.getName() + "」"
                    : "定位成功";
        }
        candidates.sort(Comparator.comparingDouble((Candidate c) -> c.score).reversed());
        Calibration calib = best.map.getCalibration();
        double headingOffset = calib.getHeadingOffset() != null ? calib.getHeadingOffset() : 0;
        double mapHeading = normalizeAngle(coords.heading() + headingOffset);
        double arrowAngle = arrowAngle(calib, coords.heading());

        LocateResult r = new LocateResult();
        r.ok = true;
        r.message = message;
        r.mapId = best.map.getId();
        r.mapName = best.map.getName();
        r.floor = best.floor.getKey();
        r.floorName = best.floor.getName();
        r.svgX = round(best.x);
        r.svgY = round(best.y);
        double[] tr = best.floor.getTransform();
        if (tr != null && tr.length == 6) {
            r.displayX = round(tr[0] * best.x + tr[1] * best.y + tr[4]);
            r.displayY = round(tr[2] * best.x + tr[3] * best.y + tr[5]);
        } else {
            r.displayX = r.svgX;
            r.displayY = r.svgY;
        }
        r.u = round4(best.x / best.floor.getWidth());
        r.v = round4(best.y / best.floor.getHeight());
        r.mapHeading = round(mapHeading);
        r.arrowAngle = round(arrowAngle);
        r.confidence = round4(Math.min(1, best.margin * 3));
        r.gameX = round(coords.x());
        r.gameY = round(coords.y());
        r.gameZ = round(coords.z());
        r.timestamp = coords.timestamp();
        List<Map<String, Object>> tops = new ArrayList<>();
        for (int i = 0; i < Math.min(3, candidates.size()); i++) {
            Candidate c = candidates.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("mapId", c.map.getId());
            m.put("mapName", c.map.getName());
            m.put("floor", c.floor.getKey());
            m.put("score", round(c.score));
            tops.add(m);
        }
        r.candidates = tops;
        return r;
    }

    // ------------------------------------------------------------ 坐标变换

    public SvgPoint worldToMap(Calibration c, double gx, double gz) {
        double ax = c.getXFromX() != null ? c.getXFromX() : nz(c.getScaleX());
        double az = c.getXFromZ() != null ? c.getXFromZ() : 0;
        double bx = c.getYFromX() != null ? c.getYFromX() : 0;
        double bz = c.getYFromZ() != null ? c.getYFromZ() : nz(c.getScaleZ());
        Correction corr = correction(c, gx, gz);
        double x = nz(c.getOriginX()) + gx * ax + gz * az + corr.x();
        double y = nz(c.getOriginY()) + gx * bx + gz * bz + corr.y();
        return new SvgPoint(x, y);
    }

    private Correction correction(Calibration c, double gx, double gz) {
        List<Calibration.CorrectionPoint> points = c.getCorrectionPoints();
        if (points == null || points.isEmpty()) {
            return new Correction(0, 0);
        }
        double power = c.getCorrectionPower() != null ? Math.max(1, c.getCorrectionPower()) : 2;
        double radius = c.getCorrectionRadius() != null && c.getCorrectionRadius() > 0
                ? c.getCorrectionRadius() : Double.POSITIVE_INFINITY;
        double total = 0, sumX = 0, sumY = 0;
        for (Calibration.CorrectionPoint p : points) {
            double d = Math.hypot(gx - p.getX(), gz - p.getZ());
            if (d < 0.05) {
                return new Correction(p.getDx(), p.getDy());
            }
            if (d > radius) {
                continue;
            }
            double w = 1 / Math.pow(Math.max(d, 0.05), power);
            total += w;
            sumX += p.getDx() * w;
            sumY += p.getDy() * w;
        }
        if (!(total > 0)) {
            return new Correction(0, 0);
        }
        return new Correction(sumX / total, sumY / total);
    }

    private double determinant(Calibration c) {
        double ax = c.getXFromX() != null ? c.getXFromX() : nz(c.getScaleX());
        double az = c.getXFromZ() != null ? c.getXFromZ() : 0;
        double bx = c.getYFromX() != null ? c.getYFromX() : 0;
        double bz = c.getYFromZ() != null ? c.getYFromZ() : nz(c.getScaleZ());
        return ax * bz - az * bx;
    }

    /** 视线方向 -> CSS 顺时针旋转角（箭头默认朝上）。 */
    private double arrowAngle(Calibration c, double headingDeg) {
        double ax = c.getXFromX() != null ? c.getXFromX() : nz(c.getScaleX());
        double az = c.getXFromZ() != null ? c.getXFromZ() : 0;
        double bx = c.getYFromX() != null ? c.getYFromX() : 0;
        double bz = c.getYFromZ() != null ? c.getYFromZ() : nz(c.getScaleZ());
        double h = Math.toRadians(headingDeg);
        double dx = Math.sin(h) * ax + Math.cos(h) * az;
        double dy = Math.sin(h) * bx + Math.cos(h) * bz;
        return normalizeAngle(Math.toDegrees(Math.atan2(dx, -dy)));
    }

    // ------------------------------------------------------------ 楼层判定

    public MapData.Floor pickFloor(MapData map, GameCoords coords) {
        String key = floorKey(map.getCalibration(), coords.y(), coords.x(), coords.z(), map);
        MapData.Floor fallback = map.getFloors().get(0);
        for (MapData.Floor f : map.getFloors()) {
            if (f.getKey().equals(key)) {
                return f;
            }
        }
        return fallback;
    }

    public String floorKey(Calibration c, double gameY, double gameX, double gameZ, MapData map) {
        Set<String> valid = floorKeys(map);
        if (c == null) {
            return map.getFloors().get(0).getKey();
        }

        // 1. 末路等多楼层: 高度规则(先区域后纯高度)
        if (c.getEolHeightRules() != null && !c.getEolHeightRules().isEmpty()) {
            String m = eolMatch(c, gameY, gameX, gameZ, valid);
            if (m != null) {
                return m;
            }
        }
        // 2. 优先区域
        if (c.getFloorPriorityZones() != null) {
            for (Calibration.FloorZone z : c.getFloorPriorityZones()) {
                if (matchesZone(z, gameY, gameX, gameZ) && valid.contains(z.getFloor())) {
                    return z.getFloor();
                }
            }
        }
        // 3. 采样点(带水平/垂直半径)
        if (c.getFloorSamples() != null && !c.getFloorSamples().isEmpty()
                && c.getFloorSampleRadius() != null && c.getFloorSampleRadius() > 0) {
            double radius = c.getFloorSampleRadius();
            double yRadius = c.getFloorSampleYRadius() != null ? c.getFloorSampleYRadius() : Double.POSITIVE_INFINITY;
            Calibration.FloorSample best = null;
            double bestScore = Double.MAX_VALUE;
            for (Calibration.FloorSample s : c.getFloorSamples()) {
                double horizontal = Math.hypot(gameX - s.getX(), gameZ - s.getZ());
                double dy = Math.abs(gameY - s.getY());
                if (horizontal > radius || dy > yRadius || !valid.contains(s.getFloor())) {
                    continue;
                }
                double score = horizontal + dy * 5;
                if (score < bestScore) {
                    bestScore = score;
                    best = s;
                }
            }
            if (best != null) {
                return best.getFloor();
            }
        }
        // 4. 普通区域
        if (c.getFloorZones() != null) {
            for (Calibration.FloorZone z : c.getFloorZones()) {
                if (matchesZone(z, gameY, gameX, gameZ) && valid.contains(z.getFloor())) {
                    return z.getFloor();
                }
            }
        }
        // 5. 高度带(按数据顺序，取第一个 gameY <= maxY)
        if (c.getFloorBands() != null) {
            for (Calibration.FloorBand b : c.getFloorBands()) {
                if (gameY <= b.getMaxY() && valid.contains(b.getFloor())) {
                    return b.getFloor();
                }
            }
        }
        return map.getFloors().get(0).getKey();
    }

    private String eolMatch(Calibration c, double y, double x, double z, Set<String> valid) {
        List<Calibration.EolHeightRule> rules = c.getEolHeightRules();
        // 第一轮: 高度带内且命中区域多边形
        for (Calibration.EolHeightRule rule : rules) {
            if (!valid.contains(rule.getFloor()) || !inHeight(rule.getHeight(), y)) {
                continue;
            }
            if (rule.getZones() != null) {
                for (Calibration.EolZone zone : rule.getZones()) {
                    if (inHeight(zone.getHeight(), y) && inPolygon(zone.getPoints(), x, z)) {
                        return rule.getFloor();
                    }
                }
            }
        }
        // 第二轮: 仅高度带
        for (Calibration.EolHeightRule rule : rules) {
            if (valid.contains(rule.getFloor()) && inHeight(rule.getHeight(), y)) {
                return rule.getFloor();
            }
        }
        return null;
    }

    private boolean matchesZone(Calibration.FloorZone zone, double gy, double gx, double gz) {
        boolean inXz;
        if (zone.getPoints() != null && zone.getPoints().length >= 3) {
            double eps = zone.getBoundaryEpsilon() != null ? zone.getBoundaryEpsilon() : 0.35;
            inXz = inPolygonWithBoundary(zone.getPoints(), gx, gz, eps);
        } else {
            boolean inX = (zone.getMinX() == null || gx >= zone.getMinX())
                    && (zone.getMaxX() == null || gx <= zone.getMaxX());
            boolean inZ = (zone.getMinZ() == null || gz >= zone.getMinZ())
                    && (zone.getMaxZ() == null || gz <= zone.getMaxZ());
            inXz = inX && inZ;
        }
        if (!inXz) {
            return false;
        }
        boolean inY = (zone.getMinY() == null || gy >= zone.getMinY())
                && (zone.getMaxY() == null || gy <= zone.getMaxY());
        if (inY && zone.getPlaneY() != null) {
            Calibration.PlaneY p = zone.getPlaneY();
            double tolerance = p.getTolerance() != null ? p.getTolerance() : 1;
            double expected = p.getX() * gx + p.getZ() * gz + p.getC();
            inY = Math.abs(gy - expected) <= tolerance;
        }
        return inY;
    }

    private boolean inHeight(double[] range, double y) {
        return range != null && range.length == 2 && y >= range[0] && y < range[1];
    }

    private boolean inPolygon(double[][] points, double gx, double gz) {
        if (points == null || points.length < 3) {
            return false;
        }
        boolean inside = false;
        for (int i = 0, j = points.length - 1; i < points.length; j = i++) {
            double xi = points[i][0], zi = points[i][1];
            double xj = points[j][0], zj = points[j][1];
            if (((zi > gz) != (zj > gz))
                    && (gx < (xj - xi) * (gz - zi) / ((zj - zi) == 0 ? Double.MIN_VALUE : (zj - zi)) + xi)) {
                inside = !inside;
            }
        }
        return inside;
    }

    private boolean inPolygonWithBoundary(double[][] points, double gx, double gz, double eps) {
        if (points == null || points.length < 3) {
            return false;
        }
        for (int i = 0, j = points.length - 1; i < points.length; j = i++) {
            double xi = points[i][0], zi = points[i][1];
            double xj = points[j][0], zj = points[j][1];
            double vx = xi - xj, vz = zi - zj;
            double wx = gx - xj, wz = gz - zj;
            double len2 = vx * vx + vz * vz;
            double t = len2 > 0 ? Math.max(0, Math.min(1, (wx * vx + wz * vz) / len2)) : 0;
            double px = xj + t * vx, pz = zj + t * vz;
            if (Math.hypot(gx - px, gz - pz) <= eps) {
                return true;
            }
        }
        return inPolygon(points, gx, gz);
    }

    private Set<String> floorKeys(MapData map) {
        Set<String> keys = new java.util.HashSet<>();
        for (MapData.Floor f : map.getFloors()) {
            keys.add(f.getKey());
        }
        return keys;
    }

    // ------------------------------------------------------------ helpers

    private static double nz(Double v) {
        return v != null && Double.isFinite(v) ? v : 0;
    }

    private static double normalizeAngle(double a) {
        a = a % 360;
        if (a < 0) {
            a += 360;
        }
        return a;
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static String fmt(double v) {
        return String.format("%.2f", v);
    }

    public record SvgPoint(double x, double y) {
    }

    private record Correction(double x, double y) {
    }

    private record Candidate(MapData map, MapData.Floor floor, double x, double y, double margin, double score) {
    }

    public static class LocateResult {
        public boolean ok;
        public String message;
        public String mapId;
        public String mapName;
        public String floor;
        public String floorName;
        public Double svgX;
        public Double svgY;
        public Double displayX;
        public Double displayY;
        public Double u;
        public Double v;
        public Double mapHeading;
        public Double arrowAngle;
        public Double confidence;
        public Double gameX;
        public Double gameY;
        public Double gameZ;
        public String timestamp;
        public List<Map<String, Object>> candidates;

        static LocateResult error(String message) {
            LocateResult r = new LocateResult();
            r.ok = false;
            r.message = message;
            return r;
        }
    }
}
