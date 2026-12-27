package com.memoframe.app.magazine;

import com.memoframe.app.media.Photo;
import java.util.List;

/** 用数据记录封面与内页的内容，渲染时再决定页面像素尺寸。 */
public record Magazine(long id, String title, String album, long startAt, long endAt, String status, String coverStyle,List<Page> pages) {
    public record Page(long id, int order, String type, String title, String story, String place, List<Photo> photos) {}
}
