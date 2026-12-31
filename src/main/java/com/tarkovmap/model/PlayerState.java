package com.tarkovmap.model;

/** 多人联机玩家位置（x/y 为地图显示坐标，与前端图钉一致）。 */
public class PlayerState {
    public String id;
    public String mapId;
    public String floor;
    public Double x;
    public Double y;
    public Double arrowAngle;
    public Double gameX;
    public Double gameY;
    public Double gameZ;
    public long updatedAt;
}
