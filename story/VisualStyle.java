package com.memoframe.app.story;

public enum VisualStyle {
    PAPER("纸本杂志"), POLAROID("胶片拍立得"), CINEMA("电影宽幅");

    public final String title;
    VisualStyle(String title) { this.title = title; }
}
