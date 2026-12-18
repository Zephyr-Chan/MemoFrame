package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.database.DatabaseUtils;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import java.time.LocalDate;

/** Local-only home for the app's organizing, creation, and account-level tools. */
public final class ProfileActivity extends ToolActivity {
    private TextView[] values;
    private TextView accountName;
    private boolean importing;

    public static Intent open(Context context) { return new Intent(context, ProfileActivity.class); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("个人中心");
        status.setText("照片、记忆与作品都保存在这台设备上。常用模块集中放在这里。");

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout page = column();
        page.setPadding(dp(3), dp(3), dp(3), dp(22));
        scroll.addView(page);
        content(scroll);

        page.addView(hero());
        page.addView(section("我的账户", "本机资料与社群记录"));
        addGrid(page,new Shortcut[]{
                new Shortcut("账户资料","昵称、头像与简介",R.drawable.ic_profile,()->startActivity(new Intent(this,AccountActivity.class))),
                new Shortcut("我的动态","打开社群 Mine",R.drawable.ic_community,()->startActivity(new Intent(this,MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("tab",1).putExtra("community_scope","mine")))
        });
        addGrid(page,new Shortcut[]{
                new Shortcut("AI 连接","ModelScope 凭据与演示测试",R.drawable.ic_settings,()->startActivity(new Intent(this,ModelScopeSettingsActivity.class))),
                new Shortcut("相册筛选","自动读取范围与排除",R.drawable.ic_library,()->startActivity(new Intent(this,AlbumFilterActivity.class)))
        });
        page.addView(section("我的记录", "本机资料一览"));
        values = addStats(page);
        page.addView(section("整理与回顾", "把照片变成可寻找的记忆"));
        addGrid(page, new Shortcut[]{
                new Shortcut("记忆文件夹", "自定义主题与照片脉络", R.drawable.ic_memory,
                        () -> startActivity(CollectionActivity.open(this))),
                new Shortcut("足迹地图", "世界地点与旅行照片", R.drawable.ic_discover,
                        () -> startActivity(new Intent(this, TripActivity.class))),
                new Shortcut("地图相册", "GPS 定位与手动地点标注", R.drawable.ic_location,
                        () -> startActivity(new Intent(this, MapAlbumActivity.class))),
                new Shortcut("时光回顾", "旧照片与记忆事件", R.drawable.ic_calendar,
                        () -> startActivity(MemoryActivity.open(this, "candidate", 0))),
                new Shortcut("位置复核", "查看附近照片的位置建议", R.drawable.ic_discover,
                        () -> startActivity(new Intent(this, PlaceSuggestionActivity.class)))
        });

        page.addView(section("创作与档案", "从一张照片到一本自己的杂志"));
        addGrid(page, new Shortcut[]{
                new Shortcut("杂志创作", "最多 9 张 · 翻页与导出", R.drawable.ic_create,
                        () -> startActivity(MagazineActivity.open(this))),
                new Shortcut("故事模板", "选片数量、海报排版与风格", R.drawable.ic_create,
                        () -> startActivity(StoryActivity.create(this, 0))),
                new Shortcut("作品档案", "草稿与已导出的作品", R.drawable.ic_archive,
                        () -> startActivity(ArchiveActivity.open(this))),
                new Shortcut("时间线 Timeline", "按拍摄日期浏览", R.drawable.ic_calendar,
                        () -> startActivity(new Intent(this, CalendarActivity.class)))
        });

        page.addView(section("应用与后续", "本地功能与开发预留"));
        addGrid(page, new Shortcut[]{
                new Shortcut("通知收件箱", "回顾、创作与地点消息", R.drawable.ic_info,
                        () -> startActivity(InboxActivity.open(this))),
                new Shortcut("通知偏好", "分类开关与免打扰时段", R.drawable.ic_settings,
                        () -> startActivity(NotificationPreferencesActivity.open(this))),
                new Shortcut("设置与统计", "主题、回顾与空间统计", R.drawable.ic_settings,
                        () -> startActivity(SettingsActivity.open(this))),
                new Shortcut("共享空间", "角色与邀请模型已预留", R.drawable.ic_share, this::futureSharing)
        });
        page.addView(demoCard());
        loadStats();
    }

    @Override protected void onResume() {
        super.onResume();
        if (values != null) loadStats();
    }

    private View hero() {
        LinearLayout card = column();
        card.setPadding(dp(21), dp(20), dp(21), dp(19));
        card.setBackgroundResource(R.drawable.profile_hero);
        TextView eyebrow = text("MEMOFRAME  ·  PERSONAL SPACE", 11, 0xffd6e2f2);
        eyebrow.setLetterSpacing(.08f);
        card.addView(eyebrow);
        TextView heading = text("我的影像", 25, android.graphics.Color.WHITE);
        accountName=heading;
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(13);
        card.addView(heading, headingParams);
        TextView note = text("整理照片 · 记录行程 · 创作杂志", 13, 0xffd6e2f2);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(8);
        card.addView(note, noteParams);
        return card;
    }

    private View section(String title, String note) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.VERTICAL);
        TextView heading = text(title, 18, R.color.ink);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(heading);
        TextView subtitle = text(note, 12, R.color.muted);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(3);
        row.addView(subtitle, subtitleParams);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(19);
        params.bottomMargin = dp(9);
        row.setLayoutParams(params);
        return row;
    }

    private TextView[] addStats(LinearLayout page) {
        TextView[] result = new TextView[4];
        String[] captions = {"张影像", "条记忆", "段行程", "件作品"};
        LinearLayout row = null;
        for (int i = 0; i < result.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                page.addView(row);
            }
            LinearLayout tile = column();
            tile.setGravity(Gravity.CENTER_VERTICAL);
            tile.setPadding(dp(14), dp(12), dp(12), dp(12));
            tile.setBackgroundResource(R.drawable.row_background);
            TextView number = text("—", 23, R.color.ink);
            number.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tile.addView(number);
            TextView caption = text(captions[i], 12, R.color.muted);
            LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(-1, -2);
            captionParams.topMargin = dp(2);
            tile.addView(caption, captionParams);
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(0, dp(72), 1f);
            if (i % 2 == 1) tileParams.leftMargin = dp(9);
            else tileParams.rightMargin = dp(9);
            row.addView(tile, tileParams);
            result[i] = number;
        }
        return result;
    }

    private void addGrid(LinearLayout page, Shortcut[] shortcuts) {
        for (int i = 0; i < shortcuts.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(tile(shortcuts[i]), new LinearLayout.LayoutParams(0, dp(112), 1f));
            if (i + 1 < shortcuts.length) {
                View gap = new View(this);
                row.addView(gap, new LinearLayout.LayoutParams(dp(9), 1));
                row.addView(tile(shortcuts[i + 1]), new LinearLayout.LayoutParams(0, dp(112), 1f));
            }
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = dp(9);
            page.addView(row, rowParams);
        }
    }

    private View tile(Shortcut shortcut) {
        LinearLayout tile = column();
        tile.setPadding(dp(13), dp(12), dp(11), dp(10));
        tile.setBackgroundResource(R.drawable.row_background);
        ImageView icon = new ImageView(this);
        icon.setImageResource(shortcut.icon());
        icon.setColorFilter(getColor(R.color.accent));
        tile.addView(icon, new LinearLayout.LayoutParams(dp(21), dp(21)));
        TextView title = text(shortcut.title(), 14, R.color.ink);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(7);
        tile.addView(title, titleParams);
        TextView note = text(shortcut.note(), 11, R.color.muted);
        note.setMaxLines(1);
        note.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tile.addView(note);
        tile.setContentDescription(shortcut.title() + "，" + shortcut.note());
        tile.setOnClickListener(view -> UiMotion.tap(view, shortcut.click()));
        return tile;
    }

    private View demoCard() {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(15), dp(12), dp(13), dp(12));
        card.setBackgroundResource(R.drawable.row_background);
        LinearLayout copy = column();
        TextView heading = text("不上传照片，也能先体验", 15, R.color.ink);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        copy.addView(heading);
        TextView note = text("添加 9 张离线样片 · 部分地点为虚构演示数据", 11, R.color.muted);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(4);
        copy.addView(note, noteParams);
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView load = text("添加", 13, R.color.accent);
        load.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        load.setPadding(dp(12), dp(9), dp(12), dp(9));
        load.setBackgroundResource(R.drawable.pill_selected);
        card.addView(load);
        card.setContentDescription("添加 9 张离线演示照片");
        card.setOnClickListener(view -> UiMotion.tap(view, this::loadSamples));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(7);
        card.setLayoutParams(params);
        return card;
    }

    private void loadSamples() {
        if (importing) return;
        importing = true;
        status.setText("正在准备 9 张本地演示照片…");
        stores.io.execute(() -> {
            try {
                stores.demo.loadExpanded(LocalDate.now());
                int count = stores.demo.count();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    importing = false;
                    status.setText("已准备 " + count + " 张样片，照片原件不会被修改。");
                    Intent intent = new Intent(this, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            .putExtra("tab", 2).putExtra("demo", true);
                    startActivity(intent);
                    finish();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    importing = false;
                    status.setText(errorMessage(error));
                });
            }
        });
    }

    private void loadStats() {
        stores.io.execute(() -> {
            try {
                var db = stores.db.getReadableDatabase();
                var account=stores.social.account();
                long[] counts = {
                        DatabaseUtils.longForQuery(db, "SELECT count(*) FROM media_asset", null),
                        DatabaseUtils.longForQuery(db, "SELECT count(*) FROM memory_event WHERE hidden=0", null),
                        DatabaseUtils.longForQuery(db, "SELECT count(*) FROM trip", null),
                        DatabaseUtils.longForQuery(db, "SELECT (SELECT count(*) FROM export_record)"
                                + "+(SELECT count(*) FROM magazine_export)+(SELECT count(*) FROM trip_export)", null)
                };
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || values == null) return;
                    for (int i = 0; i < values.length; i++) values[i].setText(Long.toString(counts[i]));
                    if(accountName!=null)accountName.setText(account.name());
                });
            } catch (RuntimeException error) {
                runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) status.setText(errorMessage(error)); });
            }
        });
    }

    private void futureSharing() {
        new AlertDialog.Builder(this).setTitle("共享空间 · 后续迭代")
                .setMessage("目前已为创建者、参与者、邀请状态与角色权限预留本地数据模型。账号、云端同步和多人实时操作尚未接入。")
                .setPositiveButton("知道了", null).show();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor((color >>> 24) == 0x7f ? getColor(color) : color);
        return label;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private record Shortcut(String title, String note, int icon, Runnable click) {}
}
