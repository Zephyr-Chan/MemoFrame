package com.memoframe.app.story;

import com.memoframe.app.media.Photo;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public record Story(long id, long event, String title, String template, String posterLayout,
                    String visualStyle, List<Item> items) {
    public Story(long id, long event, String title, String template, List<Item> items) {
        this(id, event, title, template, PosterLayout.DOUBLE_COLUMN.name(), VisualStyle.PAPER.name(), items);
    }

    public Story {
        PosterLayout.valueOf(posterLayout);
        VisualStyle.valueOf(visualStyle);
        items = List.copyOf(items);
    }

    public record Item(Photo photo, String caption, Edit edit) {}

    public record Edit(int rotation, float left, float top, float right, float bottom) {
        public Edit {
            if (rotation < 0 || rotation > 270 || rotation % 90 != 0
                    || !(left >= 0 && top >= 0 && left < right && top < bottom && right <= 1 && bottom <= 1)) {
                throw new IllegalArgumentException("无效的裁剪或旋转参数");
            }
        }

        public static Edit original() { return new Edit(0, 0, 0, 1, 1); }
        public Edit rotate() {
            return new Edit((rotation + 90) % 360, 1 - bottom, left, 1 - top, right);
        }

        public String json() {
            try {
                return new JSONObject().put("v", 1).put("rotation", rotation)
                        .put("crop", new JSONArray().put(left).put(top).put(right).put(bottom)).toString();
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        public static Edit read(String json) {
            try {
                JSONObject value = new JSONObject(json);
                JSONArray crop = value.optJSONArray("crop");
                if (crop == null) return original();
                return new Edit(value.getInt("rotation"), (float) crop.getDouble(0), (float) crop.getDouble(1),
                        (float) crop.getDouble(2), (float) crop.getDouble(3));
            } catch (JSONException invalid) {
                throw new IllegalArgumentException("无法读取草稿裁剪参数", invalid);
            }
        }
    }
}
