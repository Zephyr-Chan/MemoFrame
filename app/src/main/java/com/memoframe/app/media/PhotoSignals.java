package com.memoframe.app.media;

/** 从图像像素提取清晰度和曝光等指标，作为本地选片依据。
 * Pixel measurements are technical clues, not trained aesthetic or subject-understanding scores. */
public final class PhotoSignals {
    public record Result(int score,double mean,double dark,double light,double aspect) {}
    /** 在缩小的图像上统计亮度与细节变化，给出可以解释的质量指标。 */
    public static Result measure(int[] pixels,int width,int height){
        if(width<1||height<1||pixels.length!=(long)width*height)throw new IllegalArgumentException("无效的图像尺寸");
        long sum=0;int dark=0,light=0;
        for(int pixel:pixels){int luma=DHash.gray(pixel);sum+=luma;if(luma<12)dark++;if(luma>243)light++;}
        return new Result((int)Math.round(100*DHash.quality(pixels,width,height)),sum/(255.0*pixels.length),
                dark/(double)pixels.length,light/(double)pixels.length,width/(double)height);
    }
    /** 结合画面测量给出封面选片建议。 */
    public static String coverAdvice(Result result){
        return result.aspect()>1.15?"横幅画面适合画廊留白或跨页。使用竖幅满版前，检查两侧是否会被裁切。"
                :result.aspect()<.85?"竖幅画面可尝试纸本刊头或满版封面，确认标题不会遮住人物或重要细节。"
                :"近方形画面适合留白封面；套用窄长版式时先检查裁切范围。";
    }
}
