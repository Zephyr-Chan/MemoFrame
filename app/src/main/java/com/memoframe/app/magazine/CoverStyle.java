package com.memoframe.app.magazine;
public enum CoverStyle {
    EDITORIAL("纸本刊头","大刊头、纸白留边与整幅主图"),
    OVERLAY("影像满版","整幅照片与底部标题"),
    PLATE("画廊留白","留白、完整照片与底部图注");
    public final String title,note;
    CoverStyle(String title,String note){this.title=title;this.note=note;}
}
