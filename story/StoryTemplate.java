package com.memoframe.app.story;

/** Enum names are the template keys in creation_project. */
public enum StoryTemplate {
    PAIR("双图选片", 2, 2),
    GRID4("四张选片", 4, 4),
    TIMELINE("故事序列", 1, 6);

    public final String title;
    public final int min, max;

    StoryTemplate(String title, int min, int max) {
        this.title = title;
        this.min = min;
        this.max = max;
    }

    public boolean accepts(int count) { return count >= min && count <= max; }

    public String countLabel() { return (min == max ? Integer.toString(min) : min + "–" + max) + " 张"; }
    public String label() { return title + " · " + countLabel(); }
}
