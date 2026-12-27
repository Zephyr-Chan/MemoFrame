package com.memoframe.app.memory;

import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;

/** 从候选照片生成可确认的记忆分组。 */
public final class EventCandidates {
    private static final long GAP = 3 * 60 * 60 * 1000L;

    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private EventCandidates() {}

    /** 根据照片之间的时间或地点关系建立记忆候选，用户确认后再保存。 */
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
