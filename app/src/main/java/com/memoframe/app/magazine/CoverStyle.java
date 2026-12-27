package com.memoframe.app.magazine;
/** 定义杂志封面的样式选项，供编辑和绘制共用。 */
public enum CoverStyle {
    EDITORIAL("纸本刊头","大刊头、纸白留边与整幅主图"),
    OVERLAY("影像满版","整幅照片与底部标题"),
    PLATE("画廊留白","留白、完整照片与底部图注");
    public final String title,note;
    /** 初始化 CoverStyle，将标题、note保存在实例中。 */
    CoverStyle(String title,String note){this.title=title;this.note=note;}
}
