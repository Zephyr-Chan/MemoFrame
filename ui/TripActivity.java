package com.memoframe.app.ui;

import android.Manifest;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoPlaceStore;
import com.memoframe.app.trip.TripPoint;
import com.memoframe.app.trip.TripStore;
import com.memoframe.app.trip.TripTrackingService;
import com.memoframe.app.trip.TripWidget;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class TripActivity extends ToolActivity {
    private static final int MEDIA_LOCATION = 7101, LOCATION = 7102, MEDIA_ACCESS = 7103;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private long trip;
    private boolean locationPending;
    private boolean resumed;
    private TripMapView routeMap;
    private TextView routeSummary;
    private final Runnable routeTick = this::refreshLiveRoute;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        trip = state == null ? getIntent().getLongExtra(TripTrackingService.EXTRA_TRIP_ID, 0)
                : state.getLong(TripTrackingService.EXTRA_TRIP_ID, 0);
        if (state == null) trip = getIntent().getLongExtra("trip", trip);
        findViewById(R.id.back).setOnClickListener(view -> {
            if (trip > 0) { trip = 0; list(); }
            else finish();
        });
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (trip > 0) detail(); else list();
    }

    @Override protected void onPause() {
        resumed = false;
        handler.removeCallbacks(routeTick);
        super.onPause();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(routeTick);
        routeMap = null;
        routeSummary = null;
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong(TripTrackingService.EXTRA_TRIP_ID, trip);
        super.onSaveInstanceState(state);
    }

    private void list() {
        actions.removeAllViews();
        title("足迹地图");
        status.setText("正在整理行程…");
        run(() -> new TripIndex(stores.trips.cards(), stores.trips.previews(), stores.photoPlaces.album(),
                stores.places.pendingCount()), index -> {
            var cards = index.cards();
            PhotoTimeline<TripStore.Card> timeline = new PhotoTimeline<>(this, card -> {
                trip = card.id();
                detail();
            });
            var entries = new java.util.ArrayList<PhotoTimeline.Entry<TripStore.Card>>();
            for (TripStore.Card card : cards) {
                String range = date(card.startAt());
                if (!sameDay(card.startAt(), card.endAt())) range += " — " + date(card.endAt());
                TripStore.Preview preview = index.previews().get(card.id());
                YearMonth month = YearMonth.from(Instant.ofEpochMilli(card.startAt()).atZone(ZoneId.systemDefault()));
                entries.add(new PhotoTimeline.Entry<>(month, card.title(), range + "  ·  " + card.photoCount() + " 张照片",
                        preview == null ? "" : preview.place(), PhotoTimeline.previews(card.cover(),
                        preview == null ? List.of() : preview.photos()), card));
            }
            timeline.replace(entries);
            LinearLayout screen = new LinearLayout(this);
            screen.setOrientation(LinearLayout.VERTICAL);
            FootprintSummary summary = new FootprintSummary(this,index.album(),cards.size());
            LinearLayout.LayoutParams summaryParams=new LinearLayout.LayoutParams(-1,dp(116));
            summaryParams.bottomMargin=dp(12);
            screen.addView(summary,summaryParams);
            WorldPhotoMapView world = new WorldPhotoMapView(this);
            world.photos(index.album().located(), group -> {
                long[] ids = group.stream().mapToLong(item -> item.photo().id()).toArray();
                startActivity(new Intent(this, GalleryActivity.class).putExtra("ids", ids).putExtra("photo", ids[0]));
            });
            screen.addView(world, new LinearLayout.LayoutParams(-1, dp(260)));
            TextView heading = label("世界足迹  ·  " + index.album().located().size() + " 张已定位照片", 14);
            heading.setTextColor(getColor(R.color.muted));
            heading.setPadding(dp(5),dp(10),dp(5),dp(10));
            screen.addView(heading);
            if (cards.isEmpty()) {
                TextView empty = label("还没有行程\n从照片地点整理，或手动创建一段旅程", 16);
                empty.setGravity(android.view.Gravity.CENTER);
                empty.setTextColor(getColor(R.color.muted));
                screen.addView(empty,new LinearLayout.LayoutParams(-1,0,1));
            } else screen.addView(timeline,new LinearLayout.LayoutParams(-1,0,1));
            content(screen);
            status.setText(cards.isEmpty() ? "行程会保存在本机。你可以随时编辑游记或删除记录。"
                    : cards.size() + " 段行程 · 长按手机桌面可添加行程组件");
            actions.removeAllViews();
            action("从照片地点整理", this::scanPlaces);
            action("补全地点名称", () -> {
                enableActions(false); status.setText("正在查询地点名称…");
                run(() -> {
                    var names=new com.memoframe.app.media.PlaceNames(this);
                    var keys=new java.util.HashSet<String>();
                    for(var photo:index.album().located()) {
                        String key=String.format(Locale.ROOT,"%.2f:%.2f",photo.latitude(),photo.longitude());
                        if(keys.size()>=12) break;
                        if(keys.add(key)) names.resolve(photo.latitude(),photo.longitude(),"");
                    }
                    return true;
                }, done -> list());
            });
            if (index.pending() > 0) action("复核 " + index.pending() + " 条附近位置推算",
                    () -> startActivity(new Intent(this, PlaceSuggestionActivity.class)));
            action("手动创建行程", this::createManual);
        });
    }

    private record TripIndex(List<TripStore.Card> cards, Map<Long, TripStore.Preview> previews,
                             PhotoPlaceStore.Album album, int pending) {}

    private void scanPlaces() {
        if (com.memoframe.app.media.PhotoAccess.scope(this) == com.memoframe.app.media.PhotoAccess.Scope.NONE) {
            status.setText("需要先授权访问照片，才能读取拍摄地点。");
            requestPermissions(com.memoframe.app.media.PhotoAccess.permissions(), MEDIA_ACCESS);
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            status.setText("正在请求原始照片位置权限…");
            requestPermissions(new String[]{Manifest.permission.ACCESS_MEDIA_LOCATION}, MEDIA_LOCATION);
            return;
        }
        indexPlaces();
    }

    private void indexPlaces() {
        status.setText("正在读取照片 GPS 并按拍摄时间整理…");
        enableActions(false);
        run(() -> {
            int located = stores.places.scan();
            int created = stores.trips.createAutomatic();
            int suggestions = stores.places.suggestNearby();
            return new int[]{located, created, suggestions};
        }, result -> {
            enableActions(true);
            status.setText(result[0] + " 张照片带 GPS 信息 · 新整理出 " + result[1]
                    + " 段行程 · " + result[2] + " 张附近照片有待确认的位置建议。原图不会移动。 ");
            TripWidget.refresh(this);
            list();
        }, error -> {
            enableActions(true);
            status.setText(errorMessage(error) + "。请确认系统相册和原始照片位置权限。 ");
        });
    }

    private void createManual() {
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("例如：杭州周末散步");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LocalDate[] dates = {LocalDate.now(), LocalDate.now()};
        LinearLayout form = new LinearLayout(this);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        form.setOrientation(LinearLayout.VERTICAL);
        form.addView(name);
        android.widget.Button start = new android.widget.Button(this);
        android.widget.Button end = new android.widget.Button(this);
        styleDate(start, "开始日期", dates[0]);
        styleDate(end, "结束日期", dates[1]);
        start.setOnClickListener(view -> chooseDate(dates, 0, start, end));
        end.setOnClickListener(view -> chooseDate(dates, 1, start, end));
        form.addView(start);
        form.addView(end);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("手动创建行程").setView(form)
                .setNegativeButton("取消", null).setPositiveButton("创建", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) { name.setError("请输入行程名称"); return; }
            long from = dates[0].atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            long until = dates[1].plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1;
            if (until < from) { status.setText("结束日期不能早于开始日期"); return; }
            dialog.dismiss();
            run(() -> stores.trips.create(title, from, until), saved -> {
                trip = saved;
                TripWidget.refresh(this);
                detail();
            });
        }));
        dialog.show();
    }

    private void chooseDate(LocalDate[] dates, int index, android.widget.Button start, android.widget.Button end) {
        LocalDate initial = dates[index];
        new DatePickerDialog(this, (picker, year, month, day) -> {
            dates[index] = LocalDate.of(year, month + 1, day);
            styleDate(start, "开始日期", dates[0]);
            styleDate(end, "结束日期", dates[1]);
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
    }

    private void styleDate(android.widget.Button button, String label, LocalDate value) {
        button.setText(label + " · " + value.format(DateTimeFormatter.ISO_LOCAL_DATE));
    }

    private record TripDetail(TripStore.Card card, List<Photo> photos, List<TripPoint> points) {}

    private void detail() {
        long selected = trip;
        run(() -> new TripDetail(stores.trips.get(selected), stores.trips.photos(selected), stores.trips.points(selected)), data -> {
            TripStore.Card card = data.card();
            title(card.title());
            status.setText(date(card.startAt()) + (sameDay(card.startAt(), card.endAt()) ? "" : " — " + date(card.endAt()))
                    + " · " + data.photos().size() + " 张照片 · " + data.points().size() + " 个地图记录点");
            ScrollView scroll = new ScrollView(this);
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(0, dp(4), 0, dp(12));
            TripMapView map = new TripMapView(this);
            routeMap = map;
            map.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(245)));
            map.setPoints(data.points());
            column.addView(map);
            routeSummary = label(data.points().size() + " 个地图点 · 照片拍摄位置和路线服务记录", 13);
            routeSummary.setTextColor(getColor(R.color.muted));
            routeSummary.setPadding(dp(5), dp(6), dp(5), 0);
            column.addView(routeSummary);
            TextView photoHeading = label("沿途照片", 18);
            photoHeading.setPadding(dp(3), dp(14), dp(3), dp(6));
            column.addView(photoHeading);
            if (data.photos().isEmpty()) {
                TextView empty = label("添加照片后，地图会标出相机记录的位置。", 14);
                empty.setTextColor(getColor(R.color.muted));
                column.addView(empty);
            } else {
                RecyclerView grid = new RecyclerView(this);
                grid.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(235)));
                new PhotoGrid(grid, 3, photo -> startActivity(MediaActivity.detail(this, photo.id())),
                        photo -> (photo.favorite() ? "★ " : "") + photo.date()).replace(data.photos());
                column.addView(grid);
            }
            TextView journalTitle = label("旅途手记", 18);
            journalTitle.setPadding(dp(3), dp(12), dp(3), dp(6));
            column.addView(journalTitle);
            EditText journal = new EditText(this);
            journal.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
            journal.setMinLines(5);
            journal.setMaxLines(12);
            journal.setHint("写下这段旅程里值得记住的事…");
            journal.setText(card.journal());
            journal.setPadding(dp(13), dp(12), dp(13), dp(12));
            journal.setBackgroundResource(R.drawable.shape_demo);
            column.addView(journal);
            android.widget.Button saveJournal = new android.widget.Button(this);
            saveJournal.setText("保存游记");
            saveJournal.setOnClickListener(view -> run(() -> {
                stores.trips.journal(selected, journal.getText().toString());
                return true;
            }, saved -> { status.setText("游记已保存到本机"); TripWidget.refresh(this); }, error -> status.setText(errorMessage(error))));
            column.addView(saveJournal);
            scroll.addView(column);
            content(scroll);
            actions.removeAllViews();
            action("添加沿途照片", () -> addPhotos(selected));
            action(TripTrackingService.active(this, selected) ? "结束路线记录" : "开始路线记录",
                    () -> toggleTracking(selected));
            action("制作明信片或旅行海报", () -> startActivity(TripArtworkActivity.open(this, selected)));
            action("行程管理", () -> new AlertDialog.Builder(this).setTitle("管理行程")
                    .setItems(new String[]{"编辑行程名称", "删除行程"}, (dialog, which) -> {
                        if (which == 0) editTrip(card);
                        if (which == 1) new AlertDialog.Builder(this).setTitle("删除这段行程？")
                                .setMessage("行程内照片关联、游记和路线点会一并删除，原相册照片仍保留。")
                                .setNegativeButton("取消", null).setPositiveButton("删除", (confirm, choice) -> run(() -> {
                                    if (TripTrackingService.active(this, selected)) TripTrackingService.stop(this);
                                    stores.trips.delete(selected);
                                    TripWidget.refresh(this);
                                    return true;
                                }, done -> { trip = 0; list(); })).show();
                    }).show());
            scheduleRouteRefresh();
        });
    }

    private void scheduleRouteRefresh() {
        handler.removeCallbacks(routeTick);
        if (resumed && trip > 0 && TripTrackingService.active(this, trip)) handler.postDelayed(routeTick, 15_000);
    }

    private void refreshLiveRoute() {
        if (!resumed || trip <= 0 || !TripTrackingService.active(this, trip)) return;
        long selected = trip;
        stores.io.execute(() -> {
            try {
                List<TripPoint> points = stores.trips.points(selected);
                runOnUiThread(() -> {
                    if (!resumed || selected != trip || routeMap == null) return;
                    routeMap.setPoints(points);
                    if (routeSummary != null) routeSummary.setText(points.size() + " 个地图点 · 照片拍摄位置和路线服务记录");
                    status.setText("路线记录中 · " + points.size() + " 个位置点。结束后可继续编辑游记。 ");
                    scheduleRouteRefresh();
                });
            } catch (RuntimeException error) {
                runOnUiThread(() -> { if (resumed) status.setText(errorMessage(new Exception(error))); });
            }
        });
    }

    private void addPhotos(long selected) {
        run(() -> stores.trips.unassignedPhotos(), choices -> EventDialogs.photos(this, "选择沿途照片", choices,
                Math.min(12, choices.size()), selectedPhotos -> run(() -> {
                    stores.trips.addPhotos(selected, selectedPhotos);
                    TripWidget.refresh(this);
                    return true;
                }, saved -> detail())));
    }

    private void toggleTracking(long selected) {
        if (TripTrackingService.active(this, selected)) {
            TripTrackingService.stop(this);
            status.setText("路线记录已结束");
            detail();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            TripTrackingService.start(this, selected);
            status.setText("路线记录已开启。你可以在通知中随时结束记录。");
            detail();
        } else {
            locationPending = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION}, LOCATION);
        }
    }

    private void editTrip(TripStore.Card card) {
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setText(card.title());
        new AlertDialog.Builder(this).setTitle("编辑行程名称").setView(name).setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> run(() -> {
                    stores.trips.rename(card.id(), name.getText().toString());
                    return true;
                }, saved -> detail())).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == MEDIA_ACCESS) {
            if (com.memoframe.app.media.PhotoAccess.scope(this) == com.memoframe.app.media.PhotoAccess.Scope.NONE) {
                status.setText("未授权访问照片，无法读取拍摄地点。你仍可手动建行程并加入照片。 ");
            } else {
                scanPlaces();
            }
        } else if (requestCode == MEDIA_LOCATION) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED) indexPlaces();
            else status.setText("已跳过照片 GPS 扫描。你仍可手动建行程并加入照片。 ");
        } else if (requestCode == LOCATION && locationPending) {
            locationPending = false;
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                TripTrackingService.start(this, trip);
                detail();
            } else status.setText("未授权定位，路线记录没有启动。你仍可使用照片地点和手动行程。 ");
        }
    }

    private TextView label(String value, int size) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(getColor(R.color.ink));
        text.setTextSize(size);
        return text;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String date(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
    }
    private static boolean sameDay(long first, long last) { return date(first).equals(date(last)); }
}
