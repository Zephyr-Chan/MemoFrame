package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.content.ClipData;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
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

/** 编辑杂志选片与排版，预览后交给渲染模块制作成品。 */
public final class MagazineActivity extends ToolActivity {
    private long issue;
    private Magazine magazine;
    private com.memoframe.app.revisit.ReviewRange lastRange;
    private ViewPager2 pager;
    private androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback pageCallback;

    /** 构造打开 MagazineActivity 的 Intent，供其他页面或系统组件发起跳转。 */
    public static Intent open(android.content.Context context) { return new Intent(context, MagazineActivity.class); }
    /** 读取持久化记录的各个字段，将它们还原为本机数据对象。 */
    public static Intent read(android.content.Context context, long issue) {
        return new Intent(context, MagazineActivity.class).putExtra("issue", issue);
    }

    /** 从 Intent 读出入口参数，初始化期刊列表及上次页码。关联操作可从 list、reader 的调用处定位。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        issue = state == null ? getIntent().getLongExtra("issue", 0) : state.getLong("issue", 0);
        findViewById(R.id.back).setOnClickListener(view -> {
            if (issue > 0) { issue = 0; magazine = null; pager = null; list(); }
            else finish();
        });
        if (state != null && state.containsKey("range_start")) lastRange = com.memoframe.app.revisit.ReviewRange.parse(state.getString("range_start"), state.getString("range_end"));
        if (issue == 0) list();
        else reader(0);
    }

    /** 每次返回前台都调用 list，保证显示的是本次返回时的内容。 */
    @Override protected void onResume() {
        super.onResume();
        if (issue == 0) list();
    }

    /** 把 issue、range_start、range_end 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong("issue", issue);
        if(lastRange!=null){state.putString("range_start",lastRange.start().toString());state.putString("range_end",lastRange.end().toString());}
        super.onSaveInstanceState(state);
    }

    /** 组件销毁前，注销监听、清空不再使用的引用。 */
    @Override protected void onDestroy() {
        if (pager != null && pageCallback != null) pager.unregisterOnPageChangeCallback(pageCallback);
        super.onDestroy();
    }

    /** 读取本机已保存的各期期刊，将封面和继续编辑入口绑定成列表。可从「杂志册」、「按相册和时间选片」定位这段界面代码。 */
    private void list() {
        title("杂志册");
        clearActions();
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
            clearActions();
            action("按相册和时间选片", this::selectAlbum);
        });
    }

    /** 读取所选相册的范围，再从相册中挑选可用于新期刊的照片。 */
    private void selectAlbum() {
        run(() -> stores.magazines.albums(), albums -> {
            List<String> choices = new java.util.ArrayList<>();
            choices.add("全部相册");
            choices.addAll(albums);
            String[] labels = choices.toArray(new String[0]);
            new AlertDialog.Builder(this).setTitle("选择一个相册").setItems(labels, (dialog, which) ->
                    selectRange("全部相册".equals(labels[which]) ? "" : labels[which])).show();
        });
    }

    /** 记录用户指定的起止日期，再从当前相册筛选可排版照片。 */
    private void selectRange(String album) {
        if (lastRange == null) lastRange = new com.memoframe.app.revisit.ReviewRange(LocalDate.now().minusMonths(3), LocalDate.now());
        DateRangeDialog.show(this, album.isEmpty() ? "筛选全部相册" : album, lastRange, "筛选照片", range -> {
            lastRange = range;
            status.setText("正在筛选 " + range.label());
            enableActions(false);
            long start = range.fromMillis(), end = range.untilMillis() - 1;
            run(() -> {
                stores.index.photos(new android.os.CancellationSignal());
                return stores.magazines.filter(album, start, end);
            }, photos -> {
                enableActions(true);
                if (photos.isEmpty()) {
                    status.setText(range.label() + " · 0 张照片，可调整范围或选择其他相册");
                    clearActions();
                    action("调整日期范围", () -> selectRange(album));
                    action("更换相册", this::selectAlbum);
                    return;
                }
                status.setText(range.label() + " · 已筛选 " + photos.size() + " 张照片");
                EventDialogs.photos(this, "选择杂志照片 · 最多 9 张", photos, 1, 9,
                        selected -> createTitle(album, start, end, selected));
            });
        });
    }

    /** 显示创建期刊的名称输入框，确认后用已选相册和日期生成新刊。 */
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

    /** 恢复当前阅读页，显示预览，并根据是否在第一页或末页决定翻页按钮可用状态。 */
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
                /** 在页码变化时记录新位置，后续操作以这页的内容为准。 */
                @Override public void onPageSelected(int position) { status.setText(pageLabel(position, data.pages().size())); }
            };
            pager.registerOnPageChangeCallback(pageCallback);
            clearActions();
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

    /** 读取当前页的标题、照片和说明作为初值，提交后重新打开同一页。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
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

    /** 根据输入目的创建编辑控件。 */
    private EditText input(String hint, String value, boolean multiline) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setText(value);
        input.setSingleLine(!multiline);
        if (multiline) input.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        return input;
    }

    /** 用当前刊名预填编辑框，保存后让阅读区重新显示新名称。 */
    private void editIssueTitle() {
        EditText name = input("杂志标题", magazine.title(), false);
        new AlertDialog.Builder(this).setTitle("编辑杂志名称").setView(name).setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> run(() -> {
                    stores.magazines.editTitle(issue, name.getText().toString());
                    return true;
                }, saved -> reader(pager.getCurrentItem()))).show();
    }

    /** 列出当前成品可用的输出格式。 */
    private void exportMenu() {
        new AlertDialog.Builder(this).setTitle("导出整本杂志")
                .setItems(new String[]{"朋友圈长图 · 单张 JPEG", "翻页文档 · 多页 PDF"}, (dialog, which) -> export(which == 1)).show();
    }

    /** 以已打开的这期杂志为输入，按用户指定的格式渲染页面，完成后再显示打开和分享入口。 */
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
            clearActions();
            action("分享整本", () -> share(output.uri(), output.mime()));
            action("继续编辑", () -> reader(pager == null ? 0 : pager.getCurrentItem()));
        }, error -> { enableActions(true); status.setText(errorMessage(error)); });
    }

    /** 将当前内容通过系统分享入口发送。分享时给接收方临时读取权，避免把应用私有路径直接当文件名传出。 */
    private void share(android.net.Uri uri, String mime) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(getContentResolver(), "MemoFrame 杂志", uri));
        startActivity(Intent.createChooser(intent, "分享杂志成品"));
    }

    private final class PageAdapter extends RecyclerView.Adapter<PageHolder> {
        private final Magazine data;
        /** 初始化 PageAdapter，将data保存在实例中。 */
        PageAdapter(Magazine data) { this.data = data; }
        /** 为编辑杂志选片与排版创建列表行，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public PageHolder onCreateViewHolder(ViewGroup parent, int type) {
            MagazinePageView page = new MagazinePageView(parent.getContext(), data, data.pages().get(type));
            page.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            return new PageHolder(page);
        }
        /** 取当前位置的列表记录重新填充复用的卡片。 */
        @Override public void onBindViewHolder(PageHolder holder, int position) { holder.bind(data.pages().get(position)); }
        /** 按当前位置区分不同类型的行，决定应创建哪一种布局。 */
        @Override public int getItemViewType(int position) { return position; }
        /** 返回适配器当前可展示的条目数，供列表测量和滚动。 */
        @Override public int getItemCount() { return data.pages().size(); }
    }

    private static final class PageHolder extends RecyclerView.ViewHolder {
        /** 保存列表行的控件和操作入口，数据变化时复用这行的视图。 */
        PageHolder(View view) { super(view); }
        /** 将当前数据绑定到目标对象。 */
        void bind(Magazine.Page page) { ((MagazinePageView) itemView).setContentDescription(page.title() + " · 第 " + (page.order() + 1) + " 页"); }
    }

    /** 生成包含当前页序号的提示。 */
    private String pageLabel(int position, int total) {
        return "第 " + (position + 1) + " / " + total + " 页  ·  左右滑动翻阅";
    }

    /** 格式化当前日期。 */
    private static String date(long time) {
        return java.time.Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE);
    }
}
