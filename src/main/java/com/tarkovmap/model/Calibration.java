package com.tarkovmap.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * 世界坐标(gameX/gameZ) -> 地图 SVG 像素坐标的标定数据。
 * 结构与来源: eftarkov.com interactive-map.js locatorConfigs（个人本地使用）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Calibration {

    private Double originX;
    private Double originY;
    // getXFromX 等 getter 会被 JavaBeans 规则推断为 "XFromX"，需显式指定 JSON 名
    @com.fasterxml.jackson.annotation.JsonProperty("xFromX")
    private Double xFromX;
    @com.fasterxml.jackson.annotation.JsonProperty("xFromZ")
    private Double xFromZ;
    @com.fasterxml.jackson.annotation.JsonProperty("yFromX")
    private Double yFromX;
    @com.fasterxml.jackson.annotation.JsonProperty("yFromZ")
    private Double yFromZ;
    private Double scaleX;
    private Double scaleZ;
    private Double headingOffset;

    private List<FloorBand> floorBands;
    private List<FloorZone> floorZones;
    private List<FloorZone> floorPriorityZones;
    private List<FloorSample> floorSamples;
    private Double floorSampleRadius;
    private Double floorSampleYRadius;
    private List<EolHeightRule> eolHeightRules;
    private List<CorrectionPoint> correctionPoints;
    private Double correctionPower;
    private Double correctionRadius;

    public Double getOriginX() {
        return originX;
    }

    public void setOriginX(Double originX) {
        this.originX = originX;
    }

    public Double getOriginY() {
        return originY;
    }

    public void setOriginY(Double originY) {
        this.originY = originY;
    }

    public Double getXFromX() {
        return xFromX;
    }

    public void setXFromX(Double xFromX) {
        this.xFromX = xFromX;
    }

    public Double getXFromZ() {
        return xFromZ;
    }

    public void setXFromZ(Double xFromZ) {
        this.xFromZ = xFromZ;
    }

    public Double getYFromX() {
        return yFromX;
    }

    public void setYFromX(Double yFromX) {
        this.yFromX = yFromX;
    }

    public Double getYFromZ() {
        return yFromZ;
    }

    public void setYFromZ(Double yFromZ) {
        this.yFromZ = yFromZ;
    }

    public Double getScaleX() {
        return scaleX;
    }

    public void setScaleX(Double scaleX) {
        this.scaleX = scaleX;
    }

    public Double getScaleZ() {
        return scaleZ;
    }

    public void setScaleZ(Double scaleZ) {
        this.scaleZ = scaleZ;
    }

    public Double getHeadingOffset() {
        return headingOffset;
    }

    public void setHeadingOffset(Double headingOffset) {
        this.headingOffset = headingOffset;
    }

    public List<FloorBand> getFloorBands() {
        return floorBands;
    }

    public void setFloorBands(List<FloorBand> floorBands) {
        this.floorBands = floorBands;
    }

    public List<FloorZone> getFloorZones() {
        return floorZones;
    }

    public void setFloorZones(List<FloorZone> floorZones) {
        this.floorZones = floorZones;
    }

    public List<FloorZone> getFloorPriorityZones() {
        return floorPriorityZones;
    }

    public void setFloorPriorityZones(List<FloorZone> floorPriorityZones) {
        this.floorPriorityZones = floorPriorityZones;
    }

    public List<FloorSample> getFloorSamples() {
        return floorSamples;
    }

    public void setFloorSamples(List<FloorSample> floorSamples) {
        this.floorSamples = floorSamples;
    }

    public Double getFloorSampleRadius() {
        return floorSampleRadius;
    }

    public void setFloorSampleRadius(Double floorSampleRadius) {
        this.floorSampleRadius = floorSampleRadius;
    }

    public Double getFloorSampleYRadius() {
        return floorSampleYRadius;
    }

    public void setFloorSampleYRadius(Double floorSampleYRadius) {
        this.floorSampleYRadius = floorSampleYRadius;
    }

    public List<EolHeightRule> getEolHeightRules() {
        return eolHeightRules;
    }

    public void setEolHeightRules(List<EolHeightRule> eolHeightRules) {
        this.eolHeightRules = eolHeightRules;
    }

    public List<CorrectionPoint> getCorrectionPoints() {
        return correctionPoints;
    }

    public void setCorrectionPoints(List<CorrectionPoint> correctionPoints) {
        this.correctionPoints = correctionPoints;
    }

    public Double getCorrectionPower() {
        return correctionPower;
    }

    public void setCorrectionPower(Double correctionPower) {
        this.correctionPower = correctionPower;
    }

    public Double getCorrectionRadius() {
        return correctionRadius;
    }

    public void setCorrectionRadius(Double correctionRadius) {
        this.correctionRadius = correctionRadius;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FloorBand {
        private String floor;
        private double maxY;

        public String getFloor() {
            return floor;
        }

        public void setFloor(String floor) {
            this.floor = floor;
        }

        public double getMaxY() {
            return maxY;
        }

        public void setMaxY(double maxY) {
            this.maxY = maxY;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FloorZone {
        private String floor;
        private double[][] points;
        private Double minX;
        private Double maxX;
        private Double minZ;
        private Double maxZ;
        private Double minY;
        private Double maxY;
        private PlaneY planeY;
        private Double boundaryEpsilon;

        public String getFloor() {
            return floor;
        }

        public void setFloor(String floor) {
            this.floor = floor;
        }

        public double[][] getPoints() {
            return points;
        }

        public void setPoints(double[][] points) {
            this.points = points;
        }

        public Double getMinX() {
            return minX;
        }

        public void setMinX(Double minX) {
            this.minX = minX;
        }

        public Double getMaxX() {
            return maxX;
        }

        public void setMaxX(Double maxX) {
            this.maxX = maxX;
        }

        public Double getMinZ() {
            return minZ;
        }

        public void setMinZ(Double minZ) {
            this.minZ = minZ;
        }

        public Double getMaxZ() {
            return maxZ;
        }

        public void setMaxZ(Double maxZ) {
            this.maxZ = maxZ;
        }

        public Double getMinY() {
            return minY;
        }

        public void setMinY(Double minY) {
            this.minY = minY;
        }

        public Double getMaxY() {
            return maxY;
        }

        public void setMaxY(Double maxY) {
            this.maxY = maxY;
        }

        public PlaneY getPlaneY() {
            return planeY;
        }

        public void setPlaneY(PlaneY planeY) {
            this.planeY = planeY;
        }

        public Double getBoundaryEpsilon() {
            return boundaryEpsilon;
        }

        public void setBoundaryEpsilon(Double boundaryEpsilon) {
            this.boundaryEpsilon = boundaryEpsilon;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PlaneY {
        private double x;
        private double z;
        private double c;
        private Double tolerance;

        public double getX() {
            return x;
        }

        public void setX(double x) {
            this.x = x;
        }

        public double getZ() {
            return z;
        }

        public void setZ(double z) {
            this.z = z;
        }

        public double getC() {
            return c;
        }

        public void setC(double c) {
            this.c = c;
        }

        public Double getTolerance() {
            return tolerance;
        }

        public void setTolerance(Double tolerance) {
            this.tolerance = tolerance;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FloorSample {
        private double x;
        private double y;
        private double z;
        private String floor;

        public double getX() {
            return x;
        }

        public void setX(double x) {
            this.x = x;
        }

        public double getY() {
            return y;
        }

        public void setY(double y) {
            this.y = y;
        }

        public double getZ() {
            return z;
        }

        public void setZ(double z) {
            this.z = z;
        }

        public String getFloor() {
            return floor;
        }

        public void setFloor(String floor) {
            this.floor = floor;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EolHeightRule {
        private String floor;
        private double[] height;
        private List<EolZone> zones;

        public String getFloor() {
            return floor;
        }

        public void setFloor(String floor) {
            this.floor = floor;
        }

        public double[] getHeight() {
            return height;
        }

        public void setHeight(double[] height) {
            this.height = height;
        }

        public List<EolZone> getZones() {
            return zones;
        }

        public void setZones(List<EolZone> zones) {
            this.zones = zones;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EolZone {
        private double[] height;
        private double[][] points;

        public double[] getHeight() {
            return height;
        }

        public void setHeight(double[] height) {
            this.height = height;
        }

        public double[][] getPoints() {
            return points;
        }

        public void setPoints(double[][] points) {
            this.points = points;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CorrectionPoint {
        private double x;
        private double z;
        private double dx;
        private double dy;

        public double getX() {
            return x;
        }

        public void setX(double x) {
            this.x = x;
        }

        public double getZ() {
            return z;
        }

        public void setZ(double z) {
            this.z = z;
        }

        public double getDx() {
            return dx;
        }

        public void setDx(double dx) {
            this.dx = dx;
        }

        public double getDy() {
            return dy;
        }

        public void setDy(double dy) {
            this.dy = dy;
        }
    }
}
