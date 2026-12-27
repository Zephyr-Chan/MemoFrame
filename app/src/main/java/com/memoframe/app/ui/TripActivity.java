package com.memoframe.app.ui;

import com.memoframe.app.media.PhotoAccess;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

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

/** 连接足迹扫描、手动行程和站点编辑，单独处理用户开启的路线记录。 */
public final class TripActivity extends ToolActivity {
    private static final int MEDIA_LOCATION = 7101, LOCATION = 7102, MEDIA_ACCESS = 7103;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private long trip;
    private boolean locationPending;
    private boolean indexingGps;
    private android.os.CancellationSignal gpsScan;
    private String scanStatus="";
    private WorldPhotoMapView worldMap;
    private boolean resumed;
    private TripMapView routeMap;
    private TextView routeSummary;
    private FootprintSummary footprintSummary;
    private TextView mapHint;
    private android.os.CancellationSignal nameScan;
    private final Runnable routeTick = this::refreshLiveRoute;

    /** 准备行程列表和定位扫描入口，读取用户指定的行程后进入相应页。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(state!=null)importTarget=state.getLong("import_target");
        trip = state == null ? getIntent().getLongExtra(TripTrackingService.EXTRA_TRIP_ID, 0)
                : state.getLong(TripTrackingService.EXTRA_TRIP_ID, 0);
        if (state == null) trip = getIntent().getLongExtra("trip", trip);
        findViewById(R.id.back).setOnClickListener(view -> {
            if (trip > 0) { trip = 0; list(); }
            else finish();
        });
    }

    /** 页面恢复时重新核对足迹地图和手动行程列表。关联操作可从 list、indexPlaces 的调用处定位。 */
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (trip > 0) detail(); else {
            list();
            if(indexingGps)return;
            if(PhotoAccess.canReadLocation(this)){
                stores.preferences.edit().putBoolean("gps_permission_prompted",true).apply();
                indexPlaces(false);
            }else if(!stores.preferences.getBoolean("gps_permission_prompted",false)){
                stores.preferences.edit().putBoolean("gps_permission_prompted",true).apply();scanPlaces();
            }
        }
    }

    /** 失去焦点时，取消尚未完成的任务、移除排队的界面回调、清空不再使用的引用。 */
    @Override protected void onPause() {
        resumed = false;
        if(nameScan!=null){nameScan.cancel();nameScan=null;}
        handler.removeCallbacks(routeTick);
        super.onPause();
    }

    /** 组件销毁前，取消尚未完成的任务、移除排队的界面回调、清空不再使用的引用。 */
    @Override protected void onDestroy() {
        handler.removeCallbacks(routeTick);
        if(gpsScan!=null)gpsScan.cancel();
        routeMap = null;
        routeSummary = null;
        super.onDestroy();
    }

    /** 把 import_target 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong("import_target",importTarget);
        state.putLong(TripTrackingService.EXTRA_TRIP_ID, trip);
        super.onSaveInstanceState(state);
    }

    private AlertDialog timelineDialog;
    private int mapVersion;
    /** 把照片的地理分组交给地图，把手动创建的行程单独交给行程列表。用户可以主动挑选旧记录导入。宿主正在退出时跳过后续界面操作。 */
    private void list() {
        if(nameScan!=null){nameScan.cancel();nameScan=null;}
        int token=++mapVersion;
        clearActions();
        title("足迹地图");
        status.setText("正在读取足迹…");
        run(() -> {
            var cards=stores.trips.manual();var album=stores.photoPlaces.album();
            return new TripIndex(cards,album,stores.places.pendingCount(),FootprintSummary.compute(this,album,cards.size()));
        }, index -> {
            if(token!=mapVersion||trip!=0||isFinishing())return;
            if(timelineDialog!=null&&timelineDialog.isShowing())return;
            var cards = index.cards();
            PhotoTimeline<TripStore.Card> timeline = new PhotoTimeline<>(this, card -> {
                if(timelineDialog!=null)timelineDialog.dismiss();
                trip = card.id();
                detail();
            });
            LinearLayout screen = new LinearLayout(this);
            screen.setOrientation(LinearLayout.VERTICAL);
            FootprintSummary summary = new FootprintSummary(this,index.stats());
            footprintSummary=summary;
            LinearLayout.LayoutParams summaryParams=new LinearLayout.LayoutParams(-1,dp(116));
            summaryParams.bottomMargin=dp(12);
            screen.addView(summary,summaryParams);
            WorldPhotoMapView world = new WorldPhotoMapView(this);
            worldMap=world;
            world.photos(index.album().located(), this::openPhotos);
            screen.addView(world, new LinearLayout.LayoutParams(-1, dp(298)));
            mapHint=label("双指缩放 · 点按查看 · 长按照片标记换封面",11);
            mapHint.setTextColor(getColor(R.color.muted));mapHint.setPadding(dp(5),dp(8),0,0);screen.addView(mapHint);
            TextView heading = label("世界足迹  ·  " + index.album().located().size() + " 张已定位照片", 14);
            heading.setTextColor(getColor(R.color.muted));
            heading.setPadding(dp(5),dp(10),dp(5),dp(10));
            screen.addView(heading);
            LinearLayout shortcuts=new LinearLayout(this);
            var cities=PhotoViews.addAction(this,shortcuts);cities.setText("城市手账");
            cities.setOnClickListener(v->startActivity(new Intent(this,CityJournalActivity.class)));
            var plans=PhotoViews.addAction(this,shortcuts);plans.setText("我的行程  "+cards.size());
            plans.setOnClickListener(v->{
                if(cards.isEmpty()){createManual();return;}
                run(stores.trips::previews,previews->{
                    if(token!=mapVersion||trip!=0||timelineDialog!=null&&timelineDialog.isShowing())return;
                    var entries = new java.util.ArrayList<PhotoTimeline.Entry<TripStore.Card>>();
                    for (TripStore.Card card : cards) {
                        String range = date(card.startAt());
                        if (!sameDay(card.startAt(), card.endAt())) range += " — " + date(card.endAt());
                        TripStore.Preview preview = previews.get(card.id());
                        YearMonth month = YearMonth.from(Instant.ofEpochMilli(card.startAt()).atZone(ZoneId.systemDefault()));
                        entries.add(new PhotoTimeline.Entry<>(month, card.title(), range + "  ·  " + card.photoCount() + " 张照片",
                                preview == null ? "" : preview.place(), PhotoTimeline.previews(card.cover(),
                                preview == null ? List.of() : preview.photos()), card));
                    }
                    timeline.replace(entries);
                    timeline.setLayoutParams(new android.view.ViewGroup.LayoutParams(-1,dp(360)));
                var dialog=new AlertDialog.Builder(this).setTitle("我的行程").setView(timeline)
                        .setPositiveButton("新建行程",(d,w)->createManual()).setNegativeButton("关闭",null).create();
                dialog.setOnDismissListener(d->{if(timeline.getParent() instanceof ViewGroup parent)parent.removeView(timeline);});
                timelineDialog=dialog;dialog.show();
                });
            });
            screen.addView(shortcuts);
            TextView create=label("＋   新建行程",16);
            create.setGravity(android.view.Gravity.CENTER);create.setTextColor(0xffffffff);
            create.setBackground(PhotoViews.roundedBackground(this,0xff243e42,26));
            var cp=new LinearLayout.LayoutParams(-1,dp(52));cp.topMargin=dp(12);
            screen.addView(create,cp);create.setOnClickListener(v->createManual());
            ScrollView scroll=new ScrollView(this);scroll.addView(screen);content(scroll);
            status.setText(scanStatus.isBlank()?"按城市看照片，按天规划旅程":scanStatus);
            clearActions();
            if(indexingGps) action("暂停扫描", () -> gpsScan.cancel());
            else action("重新扫描照片 GPS", this::scanPlaces);
            action("补全城市名称", () -> resolveCities(index.album(),cards.size()));
            if (index.pending() > 0) action("复核 " + index.pending() + " 条附近位置推算",
                    () -> startActivity(new Intent(this, PlaceSuggestionActivity.class)));
            action("导入旧版行程",()->run(stores.trips::legacy,old->{
                if(old.isEmpty()){status.setText("没有待导入的旧版行程");return;}
                ChoiceSheet.show(this,"选择要保留的旧行程",old.stream().map(c->c.title()+" · "+date(c.startAt())).toArray(String[]::new),-1,i->
                    run(()->{stores.trips.adopt(old.get(i).id());return true;},ok->{trip=old.get(i).id();detail();}));
            }));
            resolveCities(index.album(),cards.size());
        });
    }

    /** 读取已有定位记录并补充缺失地名，完成后刷新城市分组。通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。
     *  Names are slower than EXIF. Paint the map first and update only the summary in batches. */
    private void resolveCities(PhotoPlaceStore.Album album,int trips){
        if(nameScan!=null||!resumed)return;
        var names=new com.memoframe.app.media.PlaceNames(this);
        var seen=new java.util.HashSet<String>();var pending=new java.util.ArrayList<PhotoPlaceStore.Located>();
        for(var item:album.located()){
            String cell=String.format(Locale.ROOT,"%.2f:%.2f",item.latitude(),item.longitude());
            if(seen.add(cell)&&names.needsLookup(item.latitude(),item.longitude()))pending.add(item);
        }
        if(pending.isEmpty())return;
        nameScan=new android.os.CancellationSignal();var signal=nameScan;
        run(()->{
            int done=0;
            for(var item:pending){
                signal.throwIfCanceled();names.resolve(item.latitude(),item.longitude(),"");signal.throwIfCanceled();
                int completed=++done;
                if(completed%4==0||completed==pending.size()){
                    var stats=FootprintSummary.compute(this,album,trips);
                    runOnUiThread(()->{
                        if(nameScan!=signal||!resumed||trip!=0||isDestroyed()||isFinishing())return;
                        updateSummary(stats);
                        if(mapHint!=null)mapHint.setText("地点名称 "+completed+" / "+pending.size()+" · 长按照片标记换封面");
                    });
                }
            }
            return true;
        },ok->{if(nameScan!=signal)return;nameScan=null;if(mapHint!=null)mapHint.setText("双指缩放 · 点按查看 · 长按照片标记换封面");},error->{if(nameScan==signal){nameScan=null;if(mapHint!=null)mapHint.setText("部分城市暂未识别，稍后可继续补全 · 长按标记换封面");}});
    }
    /** 将统计结果绑定到地图下方的行程摘要。 */
    private void updateSummary(FootprintSummary.Stats stats){
        if(footprintSummary==null||!(footprintSummary.getParent() instanceof LinearLayout screen))return;
        int position=screen.indexOfChild(footprintSummary);var params=footprintSummary.getLayoutParams();
        screen.removeViewAt(position);footprintSummary=new FootprintSummary(this,stats);screen.addView(footprintSummary,position,params);
    }

    private record TripIndex(List<TripStore.Card> cards, PhotoPlaceStore.Album album, int pending, FootprintSummary.Stats stats) {}

    /** 检测相册授权和原始位置读取权，满足条件才进入手动触发的照片定位扫描。 */
    private void scanPlaces() {
        if (!PhotoAccess.ensureLocationAccess(this, MEDIA_ACCESS, MEDIA_LOCATION, status::setText)) return;
        indexPlaces(true);
    }

    /** 调用位置索引任务，在扫描期间展示进度，结束时刷新地图。 */
    private void indexPlaces(boolean retry) {
        if(indexingGps)return;
        indexingGps=true;
        gpsScan=new android.os.CancellationSignal();
        var signal=gpsScan;
        scanStatus="正在检索相册…";status.setText(scanStatus);
        action("暂停扫描",signal::cancel);
        run(() -> {
            stores.index.photos(signal,count -> runOnUiThread(() -> {
                if(!isDestroyed() && gpsScan==signal) {scanStatus="正在检索相册 · "+count+" 张";status.setText(scanStatus);}
            }),false);
            var result=stores.places.scan(signal,progress -> {
                var partial=progress.found()>0 && (progress.examined()==1||progress.examined()%100==0) ? stores.photoPlaces.album().located() : null;
                runOnUiThread(() -> {
                if(!isDestroyed() && gpsScan==signal){
                    scanStatus="GPS "+progress.examined()+" / "+progress.total()+" · 新增 "+progress.found()+" · 无法读取 "+progress.unreadable();
                    if(trip==0){status.setText(scanStatus);if(partial!=null&&worldMap!=null)worldMap.photos(partial,this::openPhotos);}
                }
            });},retry);
            if(retry){stores.places.suggestNearby();}
            return result;
        }, result -> {
            indexingGps=false;gpsScan=null;
            scanStatus="扫描完成 · 新增 GPS "+result.found()+" 张 · 无法读取 "+result.unreadable()+" 张";
            TripWidget.refresh(this);if(trip==0)list();
        }, error -> {
            indexingGps=false;gpsScan=null;
            scanStatus=signal.isCanceled()?"已暂停，下次从未扫描照片继续":"扫描遇到问题 · "+errorMessage(error);
            if(trip==0)list();
        });
    }

    /** 打开当前位置关联的照片列表。通过 Intent 的 ids、photo、safe_browse 传递这次操作所需参数。 */
    private void openPhotos(List<PhotoPlaceStore.Located> group) {
        if(group.isEmpty())return;
        var first=group.get(0);
        String place=com.memoframe.app.media.PlaceNames.readable(first.label());
        if(place.isBlank())place=new com.memoframe.app.media.PlaceNames(this).cached(first.latitude(),first.longitude()).label();
        String name=place.isBlank()?"地图选区":place;
        var card=PhotoViews.column(this);
        card.setPadding(dp(16),dp(8),dp(16),dp(16));
        var row=new LinearLayout(this);
        var strip=new android.widget.HorizontalScrollView(this);
        strip.addView(row);card.addView(strip);
        var dates=new java.util.TreeSet<LocalDate>();
        for(var item:group)dates.add(item.photo().date());
        var summary=label(dates.first()+"  —  "+dates.last()+"   ·   "+dates.size()+" 天",13);
        summary.setPadding(0,dp(12),0,dp(14));card.addView(summary);
        var tools=new LinearLayout(this);card.addView(tools);
        var view=PhotoViews.addAction(this,tools);view.setText("查看照片");
        var add=PhotoViews.addAction(this,tools);add.setText("加入行程");
        var dialog=new AlertDialog.Builder(this).setTitle(name+"   ·   "+group.size()+" 张").setView(card).setNegativeButton("关闭",null).show();
        java.util.function.Consumer<Photo> browse=selected->{
            dialog.dismiss();
            int start=0;
            for(int i=0;i<group.size();i++)if(group.get(i).photo().id()==selected.id()){start=i/250*250;break;}
            long[] ids=group.stream().skip(start).limit(250).mapToLong(item->item.photo().id()).toArray();
            startActivity(new Intent(this,GalleryActivity.class).putExtra("ids",ids).putExtra("photo",selected.id()).putExtra("safe_browse",true));
        };
        for(var item:group.stream().limit(16).collect(java.util.stream.Collectors.toList())){
            var tile=PhotoViews.thumbnail(this,item.photo());tile.setOnClickListener(v->browse.accept(item.photo()));
            var lp=new LinearLayout.LayoutParams(dp(98),dp(126));lp.setMarginEnd(dp(6));row.addView(tile,lp);
        }
        view.setOnClickListener(v->browse.accept(first.photo()));
        add.setOnClickListener(v->{
            dialog.dismiss();
            run(stores.trips::manual,cards->{
                if(cards.isEmpty()){createManual(group);return;}
                ChoiceSheet.show(this,"选择要加入的行程",cards.stream().map(c->c.title()+" · "+date(c.startAt())).toArray(String[]::new),-1,i->{
                    long destination=cards.get(i).id();
                    run(()->{
                        var existing=stores.trips.photos(destination).stream().map(Photo::id).collect(java.util.stream.Collectors.toSet());
                        return group.stream().map(PhotoPlaceStore.Located::photo).filter(p->!existing.contains(p.id())).collect(java.util.stream.Collectors.toList());
                    },choices->{
                        if(choices.isEmpty()){status.setText("此处照片都已加入该行程");return;}
                        EventDialogs.photos(this,name+" · 选择行程照片",choices,1,12,picked->run(()->{
                            stores.trips.addPhotos(destination,picked);TripWidget.refresh(this);return true;
                        },ok->{trip=destination;detail();}));
                    });
                });
            });
        });
    }

    /** 收集用户输入的行程标题和日期，确认后创建可手动维护的行程。 */
    private void createManual(){createManual(List.of());}
    /** 收集用户输入的行程标题和日期，确认后创建可手动维护的行程。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
    private void createManual(List<PhotoPlaceStore.Located> initialPhotos) {
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("例如：杭州周末散步");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LocalDate[] dates = {LocalDate.now(), LocalDate.now()};
        if(!initialPhotos.isEmpty()){
            dates[0]=initialPhotos.stream().map(item->item.photo().date()).min(LocalDate::compareTo).orElse(dates[0]);
            dates[1]=initialPhotos.stream().map(item->item.photo().date()).max(LocalDate::compareTo).orElse(dates[1]);
        }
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
                if(!initialPhotos.isEmpty())EventDialogs.photos(this,"选择行程照片",initialPhotos.stream().map(PhotoPlaceStore.Located::photo).collect(java.util.stream.Collectors.toList()),1,12,
                        chosen->run(()->{stores.trips.addPhotos(saved,chosen);TripWidget.refresh(this);return true;},ok->detail()));
            });
        }));
        dialog.show();
    }

    /** 打开系统日期选择器，将用户确认的年月日传给当前操作。 */
    private void chooseDate(LocalDate[] dates, int index, android.widget.Button start, android.widget.Button end) {
        LocalDate initial = dates[index];
        new DatePickerDialog(this, (picker, year, month, day) -> {
            dates[index] = LocalDate.of(year, month + 1, day);
            styleDate(start, "开始日期", dates[0]);
            styleDate(end, "结束日期", dates[1]);
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
    }

    /** 把所选日期和操作提示绑定到日期按钮。 */
    private void styleDate(android.widget.Button button, String label, LocalDate value) {
        button.setText(label + " · " + value.format(DateTimeFormatter.ISO_LOCAL_DATE));
    }

    private record TripDetail(TripStore.Card card, List<Photo> photos, List<TripPoint> points,List<TripStore.Stop> stops,Map<Long,Long> assignments) {}

    /** 按行程编号组装站点、照片和游记，把操作绑定到当前打开的行程。 */
    private void detail() {
        ++mapVersion;
        if(nameScan!=null){nameScan.cancel();nameScan=null;}
        long selected = trip;
        run(() -> new TripDetail(stores.trips.get(selected), stores.trips.photos(selected), stores.trips.points(selected),stores.trips.stops(selected),stores.trips.assignments(selected)), data -> {
            if(selected!=trip)return;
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
            var tools=new LinearLayout(this);
            var add=PhotoViews.addAction(this,tools);add.setText("＋ 添加站点");add.setOnClickListener(v->stopForm(null));
            var file=PhotoViews.addAction(this,tools);file.setText("导入文字攻略");file.setOnClickListener(v->{importTarget=selected;guide.launch(new String[]{"text/plain","text/markdown"});});
            column.addView(tools);
            int lastDay=0;
            for(var stop:data.stops()){
                if(lastDay!=stop.day()){
                    lastDay=stop.day();
                    var day=label("DAY  "+String.format(Locale.ROOT,"%02d",lastDay),14);day.setTextColor(0xff497d82);
                    day.setPadding(dp(8),dp(18),0,dp(8));column.addView(day);
                }
                var block=PhotoViews.column(this);block.setBackground(PhotoViews.roundedBackground(this,0xfff3f6f5,18));
                block.setPadding(dp(14),dp(12),dp(14),dp(12));
                var params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=dp(8);column.addView(block,params);
                var heading=label(stop.name()+"    ›",18);block.addView(heading);
                if(!stop.note().isBlank())block.addView(label(stop.note(),14));
                var related=data.photos().stream().filter(photo->data.assignments().getOrDefault(photo.id(),0L)==stop.id()).collect(java.util.stream.Collectors.toList());
                if(!related.isEmpty()){
                    var strip=new android.widget.HorizontalScrollView(this);var row=new LinearLayout(this);strip.addView(row);block.addView(strip);
                    for(var photo:related){
                        var tile=PhotoViews.thumbnail(this,photo);row.addView(tile,new LinearLayout.LayoutParams(dp(88),dp(88)));
                        tile.setOnClickListener(v->startActivity(MediaActivity.detail(this,photo.id())));
                    }
                }
                var controls=new LinearLayout(this);block.addView(controls);
                var attach=PhotoViews.addAction(this,controls);attach.setText("＋ 配图");
                attach.setOnClickListener(v->addPhotos(selected,stop));
                var navigate=PhotoViews.addAction(this,controls);navigate.setText("去这里");
                navigate.setOnClickListener(v->{
                    var uri=android.net.Uri.parse("geo:0,0?q="+android.net.Uri.encode(stop.name()));
                    try{startActivity(new Intent(Intent.ACTION_VIEW,uri));}catch(android.content.ActivityNotFoundException e){status.setText("请安装地图应用后重试");}
                });
                heading.setOnClickListener(v->stopForm(stop));
            }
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
            clearActions();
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

    /** 安排下一次实时路线更新。 */
    private void scheduleRouteRefresh() {
        handler.removeCallbacks(routeTick);
        if (resumed && trip > 0 && TripTrackingService.active(this, trip)) handler.postDelayed(routeTick, 15_000);
    }

    /** 重查本次行程的最新轨迹点，将结果交给地图并更新路线摘要。 */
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

    private long importTarget;
    private final androidx.activity.result.ActivityResultLauncher<String[]> guide=registerForActivityResult(
        new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),uri->{
            long target=importTarget;
            if(uri==null||target<=0)return;
            run(()->{
                try(var in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new java.io.IOException();
                    var buffer=new java.io.ByteArrayOutputStream();
                    byte[] chunk=new byte[4096];int count;
                    while((count=in.read(chunk))!=-1){
                        buffer.write(chunk,0,count);
                        if(buffer.size()>65536)throw new IllegalArgumentException("攻略请控制在 64 KB 内");
                    }
                    byte[] bytes=buffer.toByteArray();

                    return new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
                }
            },value->{
                EditText field=new EditText(this);field.setText(value);field.setMaxLines(10);
                new AlertDialog.Builder(this).setTitle("每天一组 · 每行写 地点 | 攻略，空行换天").setView(field)
                    .setNegativeButton("取消",null).setPositiveButton("追加站点",(d,w)->{
                        String input=field.getText().toString();
                        run(()->{stores.trips.importGuide(target,input);return true;},done->detail());
                    }).show();
            });
        });
    /** 用当前站点内容填充表单，按游览日保存名称和攻略备注。 */
    private void stopForm(TripStore.Stop stop){
        var form=PhotoViews.column(this);
        var day=new EditText(this);day.setInputType(InputType.TYPE_CLASS_NUMBER);day.setHint("第几天");day.setText(stop==null?"1":""+stop.day());
        var place=new EditText(this);place.setHint("地点或完整地址");var notes=new EditText(this);notes.setHint("开放时间、交通、想吃的菜…");
        if(stop!=null){place.setText(stop.name());notes.setText(stop.note());}
        form.addView(day);form.addView(place);form.addView(notes);
        var dialog=new AlertDialog.Builder(this).setTitle("行程站点").setView(form).setNegativeButton("取消",null).setPositiveButton("保存",null);
        if(stop!=null)dialog.setNeutralButton("移除站点",(d,w)->run(()->{stores.trips.removeStop(stop.id());return true;},ok->detail()));
        var box=dialog.show();
        box.getButton(-1).setOnClickListener(v->{
            String title=place.getText().toString(),note=notes.getText().toString(),number=day.getText().toString();
            long selected=trip;
            run(()->{stores.trips.stop(selected,stop==null?0:stop.id(),Integer.parseInt(number),title,note);return true;},ok->{box.dismiss();detail();},e->place.setError("请填写 1–365 天、地点名称和攻略"));
        });
    }
    /** 把本次选中的照片与目标记录关联，保留后续展示所需的顺序。 */
    private void addPhotos(long selected){addPhotos(selected,null);}
    /** 把本次选中的照片与目标记录关联，保留后续展示所需的顺序。 */
    private void addPhotos(long selected,TripStore.Stop stop) {
        run(() -> {
            var options=stores.trips.availableFor(selected);
            if(stop!=null){
                var names=new com.memoframe.app.media.PlaceNames(this);
                var nearby=new java.util.HashSet<Long>();
                for(var item:stores.photoPlaces.album().located()){
                    String city=names.cached(item.latitude(),item.longitude()).city();
                    if((!city.isBlank()&&stop.name().contains(city))||(!item.label().isBlank()&&item.label().contains(stop.name())))nearby.add(item.photo().id());
                }
                options.sort(java.util.Comparator.comparing(p->!nearby.contains(p.id())));
            }
            return options;
        }, choices -> EventDialogs.photos(this,stop==null?"选择沿途照片":stop.name()+" · 匹配地点优先", choices,
                Math.min(12, choices.size()), selectedPhotos -> run(() -> {
                    stores.trips.addPhotos(selected,selectedPhotos,stop==null?0:stop.id());
                    TripWidget.refresh(this);
                    return true;
                }, saved -> detail())));
    }

    /** 根据路线记录状态启动或停止采集，启动前先检查设备定位授权。 */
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

    /** 以当前行程为目标编辑文字和日期，提交后重读详情页。 */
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

    /** 根据请求码判断是读取相册、原始位置还是实时轨迹授权，继续执行对应的扫描或路线记录。 */
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == MEDIA_ACCESS) {
            if (PhotoAccess.scope(this) == PhotoAccess.Scope.NONE) {
                status.setText("未授权访问照片，无法读取拍摄地点。你仍可手动建行程并加入照片。 ");
            } else {
                scanPlaces();
            }
        } else if (requestCode == MEDIA_LOCATION) {
            if (PhotoAccess.canReadLocation(this)) indexPlaces(true);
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

    /** 创建文字控件并设置字号、文字颜色，返回给上层排版。 */
    private TextView label(String value, int size) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(getColor(R.color.ink));
        text.setTextSize(size);
        return text;
    }

    /** 格式化当前日期。 */
    private static String date(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
    }
    /** 比较两次拍摄在本地日历上是否属于同一天。 */
    private static boolean sameDay(long first, long last) { return date(first).equals(date(last)); }
}
