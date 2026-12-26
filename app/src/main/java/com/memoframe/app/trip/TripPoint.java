package com.memoframe.app.trip;

public record TripPoint(double latitude, double longitude, long recordedAt, long photoId, String label) {}
