package com.memoframe.app.ui;

import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import com.memoframe.app.R;
import com.memoframe.app.media.VideoStore.Clip;
import java.util.Locale;
import java.util.function.LongConsumer;

/** 连接视频源和播放控件，管理播放器资源释放。
 * Single owner for the visible page's decoder, clock and surface. */
final class VideoPlayback {
    private final View pause;
    private final ImageButton sound;
    private final TextView position, duration, caption;
    private final SeekBar seek;
    private final LongConsumer played;
    private final LongConsumer completedCallback;
    private final Runnable interacted;
    private MediaPlayer player;
    private TextureView screen;
    private boolean ready, dragging, fast, silent = true, paused, completed;
    private int resumeAt;
    private long active = -1;
    private String note;

    /** 缓存卡片里需要反复更新的子控件，绑定数据时直接复用这些引用。 */
    VideoPlayback(View root, LongConsumer played, LongConsumer completedCallback, Runnable interacted) {
        this.played = played;
        this.completedCallback = completedCallback;
        this.interacted = interacted;
        pause = root.findViewById(R.id.video_pause);
        sound = root.findViewById(R.id.video_volume);
        caption = root.findViewById(R.id.video_subtitle);
        position = root.findViewById(R.id.video_position);
        duration = root.findViewById(R.id.video_duration);
        seek = root.findViewById(R.id.video_seek);
        sound.setOnClickListener(v -> {
            interacted.run();
            silent = !silent;
            sound.setImageResource(silent ? R.drawable.ic_mute : R.drawable.ic_volume);
            sound.setContentDescription(root.getResources().getString(silent ? R.string.video_audio : R.string.video_mute));
            volume();
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            /** 用户拖动进度条时先更新分秒文本，实际跳转由结束拖动回调处理。 */
            @Override public void onProgressChanged(SeekBar bar, int ms, boolean user) {
                if (user) position.setText(clock(ms));
            }
            /** 拖动滑块开始时区分用户操作与程序设置的进度。 */
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; interacted.run(); }
            /** 手指松开滑块后读取最终位置，结束拖动状态。 */
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                if (ready) player.seekTo(bar.getProgress(), MediaPlayer.SEEK_CLOSEST);
                interacted.run();
            }
        });
    }

    /** 把播放时长转换为分秒显示。 */
    static String clock(int ms) {
        int t = Math.max(0,ms)/1000;
        return String.format(Locale.ROOT,"%02d:%02d",t/60,t%60);
    }

    private final Runnable tick = new Runnable() {
        /** 播放器未就绪时先返回。读到播放位置后同步时间和滑块，再用 postDelayed 安排下一次进度刷新。 */
        @Override public void run() {
            if (!ready || player == null) return;
            if (!dragging) {
                int value = player.getCurrentPosition();
                String text = clock(value);
                if (!text.contentEquals(position.getText())) position.setText(text);
                seek.setProgress(value);
            }
            seek.postDelayed(this,250);
        }
    };

    /** 将当前媒体关联到实际可用的预览控件，准备播放或显示。 */
    void attach(TextureView target, Clip clip, String text) {
        if (target == screen && active == clip.id() && player != null) return;
        release();
        if (active != clip.id()) { resumeAt = 0; paused = false; }
        completed = false;
        active = clip.id();
        note = text;
        position.setText(clock(resumeAt));
        duration.setText(clock((int)clip.duration()));
        caption.setText(R.string.video_idle);
        seek.setProgress(0);
        seek.setEnabled(false);
        screen = target;
        target.setAlpha(0f);
        target.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            /** 视频窗口准备好后将视频输出绑定到可用的纹理。 */
            @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
                if (screen == target) open(target,clip);
            }
            /** 播放窗口宽高变化时按新的区域重新适配画面。 */
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
                if (target == screen && ready) fit(player.getVideoWidth(),player.getVideoHeight());
            }
            /** 纹理即将销毁时解绑视频输出，并告诉系统谁负责释放纹理。 */
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
                if (screen == target) release();
                return true;
            }
            /** 播放器已经把新帧送到纹理，逐帧更新时无需再手动刷新控件。 */
            @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {}
        });
        if (target.isAvailable()) open(target,clip);
    }

    /** 等待播放用的纹理窗口可用，再把视频源和画面输出连接起来。不论执行成功或失败，结束时恢复可操作状态。 */
    private void open(TextureView target, Clip clip) {
        SurfaceTexture texture = target.getSurfaceTexture();
        if (texture == null || player != null) return;
        MediaPlayer mp = player = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            Surface surface = new Surface(texture);
            try { mp.setSurface(surface); } finally { surface.release(); }
            mp.setDataSource(target.getContext(),clip.uri());
            mp.setLooping(false);
            volume();
            mp.setOnVideoSizeChangedListener((p,w,h) -> { if (player == p) fit(w,h); });
            mp.setOnErrorListener((p,what,extra) -> { if (player == p) fail(); return true; });
            mp.setOnCompletionListener(p -> {
                if (p != player) return;
                completed = true;
                pause.setVisibility(View.VISIBLE);
                target.setKeepScreenOn(false);
                completedCallback.accept(clip.id());
            });
            mp.setOnPreparedListener(p -> {
                if (p != player || screen != target) return;
                ready = true;
                completed = false;
                fit(p.getVideoWidth(),p.getVideoHeight());
                int total = Math.max(1,p.getDuration());
                seek.setMax(total);
                seek.setEnabled(true);
                duration.setText(clock(total));
                caption.setText(note);
                if (resumeAt>0) p.seekTo(Math.min(resumeAt,total-1),MediaPlayer.SEEK_CLOSEST);
                if (!paused) p.start();
                target.setAlpha(1f);
                target.setKeepScreenOn(!paused);
                pause.setVisibility(paused ? View.VISIBLE : View.GONE);
                if (!paused) played.accept(clip.id());
                tick.run();
            });
            mp.prepareAsync();
        } catch (Exception e) { fail(); }
    }

    /** 根据音量或静音选项更新播放器音频输出。 */
    private void volume() {
        if (player != null) player.setVolume(silent ? 0 : 1,silent ? 0 : 1);
    }

    /** 按视频宽高和容器尺寸计算显示比例，避免画面被拉伸。 */
    private void fit(int width, int height) {
        if (screen == null || width < 1 || height < 1 || screen.getWidth()<1 || screen.getHeight()<1) return;
        float w=screen.getWidth(), h=screen.getHeight();
        float ratio=(width*h)/(height*w);
        // Fill near-portrait clips and keep the full frame of wide clips.
        boolean fill = ratio > .77f && ratio < 1.28f;
        float x = fill ? Math.max(1,ratio) : Math.min(1,ratio);
        float y = fill ? Math.max(1,1/ratio) : Math.min(1,1/ratio);
        Matrix matrix = new Matrix();
        matrix.setScale(x,y,w/2,h/2);
        screen.setTransform(matrix);
    }

    /** 切换当前项目的选中状态，随后同步依赖该状态的按钮。 */
    void toggle(long id) {
        if (!ready || id != active) return;
        interacted.run();
        if (fast) speed(false);
        paused = player.isPlaying();
        if (paused) player.pause(); else {
            if (completed) player.seekTo(0, MediaPlayer.SEEK_CLOSEST);
            completed = false;
            player.start();
            played.accept(id);
        }
        screen.setKeepScreenOn(!paused);
        pause.setVisibility(paused ? View.VISIBLE : View.GONE);
    }

    /** 对已准备好的播放器应用用户选择的倍速，并把倍速留给接下来的视频。 */
    boolean speed(boolean enabled) {
        if (!ready || paused || enabled == fast) return false;
        try {
            interacted.run();
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(enabled ? 2f : 1f));
            fast = enabled;
            if (fast) caption.setText(R.string.video_speed); else caption.setText(note);
            return true;
        } catch (RuntimeException unsupported) { return false; }
    }

    /** 将当前播放错误交给宿主展示。 */
    private void fail() {
        ready = false;
        release();
        caption.setText(R.string.video_cannot);
    }

    /** 解绑视频显示目标并释放播放器资源，避免页面退出后继续占用解码器。 */
    void release() {
        seek.removeCallbacks(tick);
        if (screen != null) {
            screen.setKeepScreenOn(false);
            screen.setSurfaceTextureListener(null);
            screen = null;
        }
        if (player != null) {
            if (ready) resumeAt = player.getCurrentPosition();
            player.release();
            player = null;
        }
        ready = dragging = fast = completed = false;
        pause.setVisibility(View.GONE);
    }

    /** 直接返回实例中保存的 completed，读取过程中不重新计算。 */
    boolean finished() { return completed; }
}
