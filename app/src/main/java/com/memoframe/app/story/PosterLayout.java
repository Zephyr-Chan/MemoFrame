package com.memoframe.app.story;

/** 根据照片数量和画幅计算海报中的图片位置。
 * Poster composition is independent of the photo-count template. */
public enum PosterLayout {
    HERO_GROUP("主图与组图"), HERO_COLLAGE("主图拼贴"), DOUBLE_COLUMN("双列组图");

    public final String title;
    /** 初始化 PosterLayout，将标题保存在实例中。 */
    PosterLayout(String title) { this.title = title; }
}
