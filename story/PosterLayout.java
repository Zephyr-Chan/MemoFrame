package com.memoframe.app.story;

/** Poster composition is independent of the photo-count template. */
public enum PosterLayout {
    HERO_GROUP("主图与组图"), HERO_COLLAGE("主图拼贴"), DOUBLE_COLUMN("双列组图");

    public final String title;
    PosterLayout(String title) { this.title = title; }
}
