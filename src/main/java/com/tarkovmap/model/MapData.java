package com.tarkovmap.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MapData {

    private String id;
    private String name;
    private String nameEn;
    private String raid;
    private List<Floor> floors;
    private List<Marker> markers;
    private Calibration calibration;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getNameEn() {
        return nameEn;
    }

    public void setNameEn(String nameEn) {
        this.nameEn = nameEn;
    }

    public String getRaid() {
        return raid;
    }

    public void setRaid(String raid) {
        this.raid = raid;
    }

    public List<Floor> getFloors() {
        return floors;
    }

    public void setFloors(List<Floor> floors) {
        this.floors = floors;
    }

    public List<Marker> getMarkers() {
        return markers;
    }

    public void setMarkers(List<Marker> markers) {
        this.markers = markers;
    }

    public Calibration getCalibration() {
        return calibration;
    }

    public void setCalibration(Calibration calibration) {
        this.calibration = calibration;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Floor {
        private String key;
        private String name;
        private String file;
        private Integer width;
        private Integer height;
        /** wiki 像素 -> 本层显示空间(高清底图) 的仿射变换 [a,b,c,d,tx,ty]，无则恒等 */
        private double[] transform;
        private String alignedFrom;

        public String getKey() {
            return key;
        }

        public void setKey(String key) {
            this.key = key;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getFile() {
            return file;
        }

        public void setFile(String file) {
            this.file = file;
        }

        public Integer getWidth() {
            return width;
        }

        public void setWidth(Integer width) {
            this.width = width;
        }

        public Integer getHeight() {
            return height;
        }

        public void setHeight(Integer height) {
            this.height = height;
        }

        public double[] getTransform() {
            return transform;
        }

        public void setTransform(double[] transform) {
            this.transform = transform;
        }

        public String getAlignedFrom() {
            return alignedFrom;
        }

        public void setAlignedFrom(String alignedFrom) {
            this.alignedFrom = alignedFrom;
        }
    }
}
