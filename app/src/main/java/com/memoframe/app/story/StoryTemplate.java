package com.memoframe.app.story;

/** 枚举故事模板，关联版式选择与页面显示名称。
 * Enum names are the template keys in creation_project. */
public enum StoryTemplate {
    PAIR("双图选片", 2, 2),
    GRID4("四张选片", 4, 4),
    TIMELINE("故事序列", 1, 6);

    public final String title;
    public final int min, max;

    /** 初始化 StoryTemplate，将标题、min、max保存在实例中。 */
    StoryTemplate(String title, int min, int max) {
        this.title = title;
        this.min = min;
        this.max = max;
    }

    /** 判断照片数量是否在模板允许的范围内。 */
    public boolean accepts(int count) { return count >= min && count <= max; }

    /** 把可接受的照片数量范围写成选片提示。 */
    public String countLabel() { return (min == max ? Integer.toString(min) : min + "–" + max) + " 张"; }
    /** 生成页面需要显示的标签。 */
    public String label() { return title + " · " + countLabel(); }
}
