package com.memoframe.app.ui;

import android.app.DatePickerDialog;
import android.content.ClipData;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.memoframe.app.R;
import com.memoframe.app.magazine.Magazine;
import com.memoframe.app.magazine.MagazineRenderer;
import com.memoframe.app.magazine.MagazineStore;
import com.memoframe.app.media.Photo;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

public final class MagazineActivity extends ToolActivity {
    private long issue;
    private Magazine magazine;
    private ViewPager2 pager;
    private androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback pageCallback;

    public static Intent open(android.content.Context context) { return new Intent(context, MagazineActivity.class); }
    public static Intent read(android.content.Context context, long issue) {
        return new Intent(context, MagazineActivity.class).putExtra("issue", issue);
    }

    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        issue = state == null ? getIntent().getLongExtra("issue", 0) : state.getLong("issue", 0);
        findViewById(R.id.back).setOnClickListener(view -> {
            if (issue > 0) { issue = 0; magazine = null; pager = null; list(); }
            else finish();
        });
        if (issue == 0) list();
        else reader(0);
    }

    @Override protected void onResume() {
        super.onResume();
        if (issue == 0) list();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong("issue", issue);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (pager != null && pageCallback != null) pager.unregisterOnPageChangeCallback(pageCallback);
        super.onDestroy();
    }

    private void list() {
        title("杂志册");
        actions.removeAllViews();
        status.setText("从相册和日期范围选出最多 9 张照片。选片只会创作副本，不会删除相册照片。 ");
        run(() -> stores.magazines.cards(), cards -> {
            Links links = new Links(this);
            for (MagazineStore.Card card : cards) links.add(card.title(), card.pageCount() + " 页 · "
                    + card.album() + "\n" + date(card.startAt()) + " — " + date(card.endAt()), card.cover(), () -> {
                issue = card.id();
                reader(0);
            });
            if (cards.isEmpty()) links.add("杂志从一组照片开始", "按相册与时间筛选后，页面会自动排成封面、内文和双图跨幅。", this::selectAlbum);
            content(links.view);
            status.setText(cards.isEmpty() ? "创建后可逐页补充标题、故事和地点，再左右翻阅。"
                    : "" + cards.size() + " 本杂志 · 最近编辑优先");
            actions.removeAllViews();
            action("按相册和时间选片", this::selectAlbum);
        });
    }

    private void selectAlbum() {
        run(() -> stores.magazines.albums(), albums -> {
            List<String> choices = new java.util.ArrayList<>();
            choices.add("全部相册");
            choices.addAll(albums);
            String[] labels = choices.toArray(String[]::new);
            new AlertDialog.Builder(this).setTitle("选择一个相册").setItems(labels, (dialog, which) ->
                    selectRange("全部相册".equals(labels[which]) ? "" : labels[which])).show();
        });
    }

    private void selectRange(String album) {
        LocalDate[] range = {LocalDate.now().minusMonths(3), LocalDate.now()};
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(4), dp(18), dp(4));
        TextView hint = new TextView(this);
        hint.setText("筛选范围可跨月，之后从结果里挑选最多 9 张。 ");
        hint.setTextColor(getColor(R.color.muted));
        panel.addView(hint);
        android.widget.Button from = new android.widget.Button(this), until = new android.widget.Button(this);
        updateRange(from, until, range);
        from.setOnClickListener(view -> datePicker(range, 0, from, until));
        until.setOnClickListener(view -> datePicker(range, 1, from, until));
        panel.addView(from);
        panel.addView(until);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(album.isEmpty() ? "筛选全部相册" : album)
                .setView(panel).setNegativeButton("取消", null).setPositiveButton("筛选照片", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (range[1].isBefore(range[0])) { status.setText("结束日期要在开始日期之后"); return; }
            dialog.dismiss();
            long start = range[0].atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            long end = range[1].plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1;
            run(() -> stores.magazines.filter(album, start, end), photos -> {
                if (photos.isEmpty()) {
                    status.setText("此相册和日期范围内没有可用照片。重新选择范围试试。 ");
                    selectRange(album);
                    return;
                }
                status.setText("已筛选 " + photos.size() + " 张照片。创建杂志会保留相册原图。 ");
                EventDialogs.photos(this, "选择杂志照片 · 最多 9 张", photos, 1, 9,
                        selected -> createTitle(album, start, end, selected));
            });
        }));
        dialog.show();
    }

    private void datePicker(LocalDate[] range, int index, android.widget.Button from, android.widget.Button until) {
        LocalDate date = range[index];
        new DatePickerDialog(this, (picker, year, month, day) -> {
            range[index] = LocalDate.of(year, month + 1, day);
            updateRange(from, until, range);
        }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth()).show();
    }

    private void updateRange(android.widget.Button from, android.widget.Button until, LocalDate[] range) {
        from.setText("开始 · " + range[0]);
        until.setText("结束 · " + range[1]);
    }

    private void createTitle(String album, long start, long end, List<Photo> selected) {
        EditText title = new EditText(this);
        title.setSingleLine(true);
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        title.setHint("例如：海边的春日周末");
        new AlertDialog.Builder(this).setTitle("为这本杂志命名").setView(title)
                .setNegativeButton("取消", null).setPositiveButton("创建并翻阅", (dialog, which) ->
                        run(() -> stores.magazines.create(title.getText().toString(), album, start, end, selected), created -> {
                            issue = created;
                            reader(0);
                        })).show();
    }

    private void reader(int initialPage) {
        run(() -> stores.magazines.get(issue), data -> {
            magazine = data;
            title(data.title());
            pager = new ViewPager2(this);
            pager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);
            pager.setClipToPadding(false);
            pager.setAdapter(new PageAdapter(data));
            content(pager);
            int index = Math.max(0, Math.min(initialPage, data.pages().size() - 1));
            pager.setCurrentItem(index, false);
            status.setText(pageLabel(index, data.pages().size()));
            pageCallback = new ViewPager2.OnPageChangeCallback() {
                @Override public void onPageSelected(int position) { status.setText(pageLabel(position, data.pages().size())); }
            };
            pager.registerOnPageChangeCallback(pageCallback);
            actions.removeAllViews();
            action("编辑本页与封面",()->ChoiceSheet.show(this,"杂志编辑",new String[]{"编辑本页标题、故事与地点","修改杂志名称","封面风格 · "+com.memoframe.app.magazine.CoverStyle.valueOf(data.coverStyle()).title},-1,choice->{
                if(choice==0){editCurrentPage();return;}
                if(choice==1){editIssueTitle();return;}
                var styles=com.memoframe.app.magazine.CoverStyle.values();
                ChoiceSheet.show(this,"封面排版",java.util.Arrays.stream(styles).map(style->style.title+" · "+style.note).toArray(String[]::new),
                        com.memoframe.app.magazine.CoverStyle.valueOf(data.coverStyle()).ordinal(),at->run(()->{
                            stores.magazines.coverStyle(issue,styles[at].name());return true;
                        },ok->reader(0)));
            }));
            action("导出整本杂志", this::exportMenu);
        });
    }

    private void editCurrentPage() {
        if (magazine == null || pager == null) return;
        Magazine.Page page = magazine.pages().get(pager.getCurrentItem());
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), 0, dp(20), 0);
        EditText title = input("页面标题", page.title(), false);
        EditText story = input("这一页的故事或注释", page.story(), true);
        EditText place = input("地点或地点标记", page.place(), false);
        form.addView(title);
        form.addView(story, new LinearLayout.LayoutParams(-1, dp(150)));
        form.addView(place);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("编辑第 " + (page.order() + 1) + " 页")
                .setView(form).setNegativeButton("取消", null).setPositiveButton("保存本页", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view ->
                run(() -> {
                    stores.magazines.editPage(page.id(), title.getText().toString(), story.getText().toString(), place.getText().toString());
                    return true;
                }, saved -> { dialog.dismiss(); reader(pager.getCurrentItem()); }, error -> status.setText(errorMessage(error)))));
        dialog.show();
    }

    private EditText input(String hint, String value, boolean multiline) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setText(value);
        input.setSingleLine(!multiline);
        if (multiline) input.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        return input;
    }

    private void editIssueTitle() {
        EditText name = input("杂志标题", magazine.title(), false);
        new AlertDialog.Builder(this).setTitle("编辑杂志名称").setView(name).setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> run(() -> {
                    stores.magazines.editTitle(issue, name.getText().toString());
                    return true;
                }, saved -> reader(pager.getCurrentItem()))).show();
    }

    private void exportMenu() {
        new AlertDialog.Builder(this).setTitle("导出整本杂志")
                .setItems(new String[]{"朋友圈长图 · 单张 JPEG", "翻页文档 · 多页 PDF"}, (dialog, which) -> export(which == 1)).show();
    }

    private void export(boolean pdf) {
        enableActions(false);
        status.setText(pdf ? "正在排版多页 PDF…" : "正在拼合杂志长图…");
        run(() -> {
            Magazine saved = stores.magazines.get(issue);
            MagazineRenderer.Result output = new MagazineRenderer(this).export(saved, pdf);
            stores.magazines.recordExport(issue, saved.title(), output.uri(), output.mime());
            return output;
        }, output -> {
            enableActions(true);
            status.setText("整本杂志已保存到相册，并登记至创作档案");
            stores.inbox.add(com.memoframe.app.revisit.LocalInbox.CREATION, "杂志导出完成",
                    "整本杂志已保存到系统相册和作品档案。", "archive",
                    "magazine-export:" + issue + ":" + output.uri());
            actions.removeAllViews();
            action("分享整本", () -> share(output.uri(), output.mime()));
            action("继续编辑", () -> reader(pager == null ? 0 : pager.getCurrentItem()));
        }, error -> { enableActions(true); status.setText(errorMessage(error)); });
    }

    private void share(android.net.Uri uri, String mime) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(getContentResolver(), "MemoFrame 杂志", uri));
        startActivity(Intent.createChooser(intent, "分享杂志成品"));
    }

    private final class PageAdapter extends RecyclerView.Adapter<PageHolder> {
        private final Magazine data;
        PageAdapter(Magazine data) { this.data = data; }
        @Override public PageHolder onCreateViewHolder(ViewGroup parent, int type) {
            MagazinePageView page = new MagazinePageView(parent.getContext(), data, data.pages().get(type));
            page.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            return new PageHolder(page);
        }
        @Override public void onBindViewHolder(PageHolder holder, int position) { holder.bind(data.pages().get(position)); }
        @Override public int getItemViewType(int position) { return position; }
        @Override public int getItemCount() { return data.pages().size(); }
    }

    private static final class PageHolder extends RecyclerView.ViewHolder {
        PageHolder(View view) { super(view); }
        void bind(Magazine.Page page) { ((MagazinePageView) itemView).setContentDescription(page.title() + " · 第 " + (page.order() + 1) + " 页"); }
    }

    private String pageLabel(int position, int total) {
        return "第 " + (position + 1) + " / " + total + " 页  ·  左右滑动翻阅";
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String date(long time) {
        return java.time.Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
    }
}
