package com.memoframe.app.ai;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 在设备上运行目标检测，把候选框和类别交给选片页面。
 * One CPU detector per analysis worker. All inference runs on the device. */
public final class LocalVision implements AutoCloseable {
    public record Subject(String label,float confidence,float centerX,float centerY) {}
    private final ObjectDetector detector;
    /** 初始化 LocalVision，将上下文保存在实例中。 */
    public LocalVision(Context context){
        var options=ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("efficientdet_lite0.tflite").build())
                .setRunningMode(RunningMode.IMAGE).setScoreThreshold(.45f).setMaxResults(5).build();
        detector=ObjectDetector.createFromOptions(context.getApplicationContext(),options);
    }
    /** 将当前图片送入随包的端侧检测器，读取检测结果供选片与构图提示使用。 */
    public List<Subject> detect(Bitmap bitmap){
        var image=new BitmapImageBuilder(bitmap).build();
        try {
            List<Subject> subjects=new ArrayList<>();
            for(var detection:detector.detect(image).detections()){
                if(detection.categories().isEmpty())continue;
                var category=detection.categories().get(0);RectF box=detection.boundingBox();
                subjects.add(new Subject(category.categoryName(),category.score(),box.centerX()/bitmap.getWidth(),box.centerY()/bitmap.getHeight()));
            }
            return List.copyOf(subjects);
        }finally{image.close();}
    }
    /** 把本机检测结果整理成用户可读的画面描述。 */
    public static String describe(List<Subject> subjects){
        if(subjects.isEmpty())return "未识别到模型支持的物体";
        List<String> labels=new ArrayList<>();
        for(Subject subject:subjects)labels.add(String.format(Locale.ROOT,"%s %.0f%%",subject.label(),subject.confidence()*100));
        return String.join(" · ",labels);
    }
    /** 结束识别时释放当前本机检测器持有的资源。 */
    @Override public void close(){detector.close();}
}
