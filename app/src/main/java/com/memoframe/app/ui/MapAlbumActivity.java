package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.Manifest;
import android.content.Intent;
import android.location.Address;
import android.location.Geocoder;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoPlaceStore.Album;
import com.memoframe.app.media.PhotoPlaceStore.Located;
import java.util.List;
import java.util.Locale;

/** Map centered photo album with a confirmed, user-editable location for every photo. */
public final class MapAlbumActivity extends ToolActivity {
    private static final int MEDIA_LOCATION = 81, MEDIA_ACCESS = 82;
    private Album album;
    private android.os.CancellationSignal gpsScan;
    private String outcome="";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("地图相册");
    }

    @Override protected void onResume() { super.onResume(); refresh(); }
    @Override protected void onDestroy(){if(gpsScan!=null)gpsScan.cancel();super.onDestroy();}

    private void refresh() {
        run(() -> {com.memoframe.app.media.OfflineCountries.load(this);return stores.photoPlaces.album();}, this::drawAlbum);
    }

    private void drawAlbum(Album value) {
        album = value;
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(3), dp(3), dp(3), dp(16));
        scroll.addView(column);

        WorldPhotoMapView map = new WorldPhotoMapView(this);
        map.photos(value.located(), this::openMarker);
        LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(-1, dp(260));
        mapParams.bottomMargin = dp(12);
        column.addView(map, mapParams);
        TextView summary = label(value.located().size() + " 张有确认地点  ·  " + value.missing().size() + " 张可补充位置", 14);
        summary.setGravity(Gravity.CENTER);
        column.addView(summary);
        section(column, "已定位 · 点击照片查看", value.located().size());
        if (value.located().isEmpty()) column.addView(note("扫描照片 GPS 后，已有位置的照片会显示在上方分布图。"));
        int shown = Math.min(80, value.located().size());
        for (int i = 0; i < shown; i++) {
            Located item = value.located().get(i);
            String location = com.memoframe.app.media.PlaceNames.readable(item.label());
            if(location.isBlank()) location=new com.memoframe.app.media.PlaceNames(this).cached(item.latitude(),item.longitude()).label();
            if(location.isBlank()) location=com.memoframe.app.media.OfflineCountries.at(item.latitude(),item.longitude());
            if(location.isBlank()) location="已记录位置";
            addPhotoRow(column, item.photo(), location + "  ·  " + item.photo().date(), () -> openPhotos(new long[]{item.photo().id()}));
        }
        section(column, "待添加地点", value.missing().size());
        if (value.missing().isEmpty()) column.addView(note("所有可见照片都已有地点，或当前相册还没有照片。"));
        int missingShown = Math.min(80, value.missing().size());
        for (int i = 0; i < missingShown; i++) {
            Photo item = value.missing().get(i);
            addPhotoRow(column, item, item.date() + "  ·  点按搜索地点或输入经纬度", () -> setLocation(item));
        }
        if (value.located().size() + value.missing().size() > 160)
            column.addView(note("列表先显示最新 80 张已定位和 80 张待补充照片。"));
        content(scroll);
        status.setText(outcome.isBlank()?"点按地图标记查看照片":outcome);
        clearActions();
        if(gpsScan!=null)action("暂停扫描",gpsScan::cancel);else action("扫描照片 GPS", this::scanGps);
        if (stores.places.pendingCount() > 0) action("复核邻近照片的位置建议", () ->
                startActivity(new Intent(this, PlaceSuggestionActivity.class)));
        action("整理邻近位置建议", () -> run(() -> stores.places.suggestNearby(), count -> {
            status.setText(count == 0 ? "附近没有可复核的地点建议" : "找到 " + count + " 条建议，等待你确认");
            refresh();
        }));
    }

    private void openMarker(List<Located> group) {
        long[] ids = group.stream().limit(100).mapToLong(item -> item.photo().id()).toArray();
        openPhotos(ids);
    }

    private void openPhotos(long[] ids) {
        if (ids.length > 0) startActivity(new Intent(this, GalleryActivity.class).putExtra("ids", ids).putExtra("photo", ids[0]));
    }

    private void scanGps() {
        if (com.memoframe.app.media.PhotoAccess.scope(this) == com.memoframe.app.media.PhotoAccess.Scope.NONE) {
            status.setText("需要先授权访问照片，才能读取拍摄地点。");
            requestPermissions(com.memoframe.app.media.PhotoAccess.permissions(), MEDIA_ACCESS);
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_MEDIA_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            status.setText("正在请求原始照片位置权限…");
            requestPermissions(new String[]{Manifest.permission.ACCESS_MEDIA_LOCATION}, MEDIA_LOCATION);
            return;
        }
        if(gpsScan!=null)return;
        gpsScan=new android.os.CancellationSignal();var signal=gpsScan;
        status.setText("正在同步相册…");clearActions();action("暂停扫描",signal::cancel);
        run(() -> {
            stores.index.photos(signal);
            return stores.places.scan(signal,progress->runOnUiThread(()->{
                if(!isDestroyed()&&gpsScan==signal)status.setText("GPS "+progress.examined()+" / "+progress.total()+" · 新增 "+progress.found()+" · 无法读取 "+progress.unreadable());
            }),false);
        }, result -> {
            gpsScan=null;outcome="扫描完成 · 新增 "+result.found()+" 张定位照片 · 无法读取 "+result.unreadable()+" 张";refresh();
        }, error -> {gpsScan=null;outcome=signal.isCanceled()?"已暂停，下次继续":errorMessage(error);refresh();});
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == MEDIA_ACCESS) {
            if (com.memoframe.app.media.PhotoAccess.scope(this) == com.memoframe.app.media.PhotoAccess.Scope.NONE) {
                status.setText("未授权访问照片，无法读取拍摄地点。你仍可手动搜索地点或输入经纬度。");
            } else {
                scanGps();
            }
        } else if (requestCode == MEDIA_LOCATION) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_MEDIA_LOCATION)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) scanGps();
            else status.setText("未授权读取照片 GPS。你仍可手动搜索地点或输入经纬度。");
        }
    }

    private void setLocation(Photo photo) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(4), dp(20), dp(4));
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("地点名称，例如：西湖断桥");
        form.addView(name);
        Button search = new Button(this);
        search.setText("搜索地点");
        form.addView(search);
        EditText latitude = coordinateInput("纬度  -90 到 90");
        EditText longitude = coordinateInput("经度  -180 到 180");
        form.addView(latitude);
        form.addView(longitude);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("为“" + photo.name() + "”添加地点")
                .setMessage("地图位置只保存到 MemoFrame 索引，不改写照片原件。")
                .setView(form).setNegativeButton("取消", null).setPositiveButton("保存地点", null).create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                try {
                    double lat = Double.parseDouble(latitude.getText().toString().trim());
                    double lon = Double.parseDouble(longitude.getText().toString().trim());
                    dialog.dismiss();
                    run(() -> { stores.photoPlaces.save(photo.id(), lat, lon, name.getText().toString()); return true; }, saved -> refresh());
                } catch (NumberFormatException invalid) {
                    latitude.setError("请输入有效数字");
                } catch (IllegalArgumentException invalid) {
                    longitude.setError(invalid.getMessage());
                }
            });
            search.setOnClickListener(view -> search(name.getText().toString(), name, latitude, longitude));
        });
        dialog.show();
    }

    private void search(String query, EditText name, EditText latitude, EditText longitude) {
        String clean = query == null ? "" : query.trim();
        if (clean.isEmpty()) { name.setError("先输入地点名称或纬度, 经度"); return; }
        String[] pair = clean.split("[,，\\s]+", -1);
        if (pair.length == 2) {
            try {
                double lat = Double.parseDouble(pair[0]), lon = Double.parseDouble(pair[1]);
                if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) {
                    latitude.setText(Double.toString(lat)); longitude.setText(Double.toString(lon));
                    return;
                }
            } catch (NumberFormatException ignored) { }
        }
        if (!Geocoder.isPresent()) { name.setError("设备没有可用的地点搜索服务，请直接输入经纬度"); return; }
        status.setText("正在搜索地点…");
        stores.io.execute(() -> {
            List<Address> results;
            try {
                results = new Geocoder(this, Locale.getDefault()).getFromLocationName(clean, 5);
                if (results == null) results = List.of();
            }
            catch (Exception error) { results = List.of(); }
            List<Address> found = results;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (found.isEmpty()) { name.setError("没有找到结果，可输入坐标"); status.setText("地点搜索没有结果"); return; }
                String[] labels = found.stream().map(address -> {
                    String label = address.getFeatureName();
                    if (label == null || label.isBlank()) label = address.getLocality();
                    if (label == null || label.isBlank()) label = clean;
                    return label + String.format(Locale.ROOT, "  ·  %.4f, %.4f", address.getLatitude(), address.getLongitude());
                }).toArray(String[]::new);
                ChoiceSheet.show(this, "选择地点", labels, -1, at -> {
                    Address picked = found.get(at);
                    name.setText(labels[at].split("  ·  ")[0]);
                    latitude.setText(Double.toString(picked.getLatitude()));
                    longitude.setText(Double.toString(picked.getLongitude()));
                    status.setText("确认位置后点击保存");
                });
            });
        });
    }

    private EditText coordinateInput(String hint) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(hint);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        return input;
    }

    private void addPhotoRow(LinearLayout column, Photo photo, String subtitle, Runnable click) {
        View row = LayoutInflater.from(this).inflate(R.layout.row_link, column, false);
        android.widget.ImageView image = row.findViewById(R.id.row_cover);
        image.setVisibility(View.VISIBLE);
        PhotoGrid.show(image, photo);
        ((TextView)row.findViewById(R.id.row_title)).setText(photo.name());
        ((TextView)row.findViewById(R.id.row_note)).setText(subtitle);
        row.setOnClickListener(view -> click.run());
        column.addView(row);
    }

    private void section(LinearLayout column, String title, int count) {
        TextView heading = label(title + "  ·  " + count, 17);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(17); params.bottomMargin = dp(8);
        column.addView(heading, params);
    }

    private TextView note(String value) {
        TextView text = label(value, 13);
        text.setPadding(dp(12), dp(14), dp(12), dp(14));
        text.setBackgroundResource(R.drawable.action_soft);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        return text;
    }

    private TextView label(String value, int size) {
        TextView text = new TextView(this);
        text.setText(value); text.setTextSize(size); text.setTextColor(getColor(R.color.ink));
        return text;
    }

}
