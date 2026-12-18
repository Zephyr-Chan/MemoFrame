package com.memoframe.app.memory;

import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;

public final class EventCandidates {
    private static final long GAP = 3 * 60 * 60 * 1000L;

    private EventCandidates() {}

    public static List<List<Photo>> group(List<Photo> ascending) {
        List<List<Photo>> candidates = new ArrayList<>();
        List<Photo> current = new ArrayList<>();
        Photo previous = null;
        for (Photo photo : ascending) {
            if ("ADDED".equals(photo.timeSource())) continue;
            if (previous != null && (!photo.date().equals(previous.date()) || photo.taken() - previous.taken() > GAP)) {
                if (current.size() >= 3) candidates.add(current);
                current = new ArrayList<>();
            }
            current.add(photo);
            previous = photo;
        }
        if (current.size() >= 3) candidates.add(current);
        return candidates;
    }
}
