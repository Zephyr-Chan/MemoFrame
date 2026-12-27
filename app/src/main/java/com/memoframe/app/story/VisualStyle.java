package com.memoframe.app.story;

/** 保存创作过程中需要复用的视觉参数。 */
public enum VisualStyle {
    PAPER("纸本杂志"), POLAROID("胶片拍立得"), CINEMA("电影宽幅");

    public final String title;
    /** 初始化 VisualStyle，将标题保存在实例中。 */
    VisualStyle(String title) { this.title = title; }
}
