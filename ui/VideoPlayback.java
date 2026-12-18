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

/** Single owner for the visible page's decoder, clock and surface. */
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
            @Override public void onProgressChanged(SeekBar bar, int ms, boolean user) {
                if (user) position.setText(clock(ms));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; interacted.run(); }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                if (ready) player.seekTo(bar.getProgress(), MediaPlayer.SEEK_CLOSEST);
                interacted.run();
            }
        });
    }

    static String clock(int ms) {
        int t = Math.max(0,ms)/1000;
        return String.format(Locale.ROOT,"%02d:%02d",t/60,t%60);
    }

    private final Runnable tick = new Runnable() {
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
            @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
                if (screen == target) open(target,clip);
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
                if (target == screen && ready) fit(player.getVideoWidth(),player.getVideoHeight());
            }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
                if (screen == target) release();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {}
        });
        if (target.isAvailable()) open(target,clip);
    }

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

    private void volume() {
        if (player != null) player.setVolume(silent ? 0 : 1,silent ? 0 : 1);
    }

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

    private void fail() {
        ready = false;
        release();
        caption.setText(R.string.video_cannot);
    }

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

    boolean finished() { return completed; }
}
