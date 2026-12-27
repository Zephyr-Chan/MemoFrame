package com.memoframe.app.trip;

/** 记录路线位置及其采集信息，供地图绘制和行程保存。 */
public record TripPoint(double latitude, double longitude, long recordedAt, long photoId, String label) {}
