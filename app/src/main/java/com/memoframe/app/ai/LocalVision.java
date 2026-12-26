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

/** One CPU detector per analysis worker. All inference runs on the device. */
public final class LocalVision implements AutoCloseable {
    public record Subject(String label,float confidence,float centerX,float centerY) {}
    private final ObjectDetector detector;
    public LocalVision(Context context){
        var options=ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("efficientdet_lite0.tflite").build())
                .setRunningMode(RunningMode.IMAGE).setScoreThreshold(.45f).setMaxResults(5).build();
        detector=ObjectDetector.createFromOptions(context.getApplicationContext(),options);
    }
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
    public static String describe(List<Subject> subjects){
        if(subjects.isEmpty())return "未识别到模型支持的物体";
        List<String> labels=new ArrayList<>();
        for(Subject subject:subjects)labels.add(String.format(Locale.ROOT,"%s %.0f%%",subject.label(),subject.confidence()*100));
        return String.join(" · ",labels);
    }
    @Override public void close(){detector.close();}
}
