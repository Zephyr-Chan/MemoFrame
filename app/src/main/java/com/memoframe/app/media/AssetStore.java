package com.memoframe.app.media;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 管理应用私有图片的文件路径和导入副本，供故事和行程长期引用。 */
public final class AssetStore {
    private final Context context;
    private final File directory;

    /** 创建 AssetStore，保存context供后续方法使用。 */
    public AssetStore(Context context) {
        this.context = context;
        directory = new File(context.getFilesDir(), "assets");
    }

    /** 检查照片是否已有可以复用的私有路径，只为仍依赖外部授权的素材准备新副本。 */
    public Prepared prepare(List<Photo> photos) throws IOException {
        Prepared prepared = new Prepared();
        try {
            for (Photo photo : photos) {
                if (photo.privatePath() != null) {
                    if (!new File(context.getFilesDir(), photo.privatePath()).isFile()) {
                        throw new IOException("Private source missing");
                    }
                } else if (!prepared.copies.containsKey(photo.id())) {
                    if (!photo.available()) throw new IllegalArgumentException("照片当前不可访问，请重新授权");
                    File target = newImageFile();
                    File temporary = new File(directory, target.getName() + ".tmp");
                    try (var source = context.getContentResolver().openInputStream(photo.uri(context.getFilesDir()))) {
                        if (source == null || Files.copy(source, temporary.toPath()) == 0) {
                            throw new IOException("Image source was empty");
                        }
                        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
                        prepared.copies.put(photo.id(), target);
                    } finally {
                        Files.deleteIfExists(temporary.toPath());
                    }
                }
            }
            return prepared;
        } catch (IOException | RuntimeException error) {
            prepared.close();
            throw error;
        }
    }

    /** 为这次图片写入分配独立文件。 */
    public File newImageFile() throws IOException {
        Files.createDirectories(directory.toPath());
        return new File(directory, UUID.randomUUID() + ".jpg");
    }

    /** 将当前时刻与拍摄时间的差转换成相对时间文案。 */
    public String relative(File file) {
        return "assets/" + file.getName();
    }

    public final class Prepared implements AutoCloseable {
        private final Map<Long, File> copies = new LinkedHashMap<>();
        private boolean committed;

        /** 将比较的两张照片分别交给对应图片控件，按用户选择连接或独立控制缩放。 */
        public void bind(SQLiteDatabase db) {
            for (var copy : copies.entrySet()) {
                ContentValues values = new ContentValues();
                values.put("private_path", relative(copy.getValue()));
                int changed = db.update("media_asset", values, "id=? AND private_path IS NULL",
                        new String[]{Long.toString(copy.getKey())});
                if (changed != 1) throw new IllegalStateException("Photo changed while storing its private copy");
            }
        }

        /** 在关联记录写入成功后确认这些素材不再是临时文件。 */
        public void committed() { committed = true; }

        /** 先看素材是否已被业务记录正式接收。尚未确认时才清理本轮暂存的照片，原片和已提交的成品都保留。 */
        @Override public void close() {
            if (committed) return;
            for (File file : copies.values()) {
                try {
                    Files.deleteIfExists(file.toPath());
                } catch (IOException cleanupError) {
                    android.util.Log.w("MemoFrame", "Could not clean up an uncommitted private copy");
                }
            }
        }
    }
}
