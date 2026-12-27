package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.widget.EditText;
import android.widget.ImageView;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.ItemTouchHelper;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import com.memoframe.app.story.ExportService;
import com.memoframe.app.story.Story;
import com.memoframe.app.story.StoryExport;
import com.memoframe.app.story.StoryRenderer;
import com.memoframe.app.story.StoryTemplate;
import com.memoframe.app.story.PosterLayout;
import com.memoframe.app.story.VisualStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** 编辑照片、故事文字和模板，保存草稿或按当前版式导出。 */
public final class StoryActivity extends ToolActivity {
    private long id;
    private Story story;
    private ImageView preview;
    private Bitmap previewBitmap;
    private boolean bound, exporting, saving;
    private ExportService.LocalBinder exporter;
    private CancellationSignal rendering;

    private final ServiceConnection exportConnection = new ServiceConnection() {
        /** 与导出服务建立连接后绑定当前任务，恢复进度显示。 */
        @Override public void onServiceConnected(ComponentName name, IBinder binder) { exporter = (ExportService.LocalBinder) binder; }
        /** 导出连接断开时清除失效的服务引用。 */
        @Override public void onServiceDisconnected(ComponentName name) { exporter = null; }
    };

    /** 打开当前内容的编辑界面。 */
    public static Intent edit(Context context, long id) {
        return new Intent(context, StoryActivity.class).putExtra("id", id);
    }

    /** 构造打开 StoryActivity 的 Intent，用 event 传递入口参数。 */
    public static Intent create(Context context, long event) {
        return new Intent(context, StoryActivity.class).putExtra("event", event);
    }

    /** 从 Intent 读出入口参数，初始化故事选片与编辑区。关联操作可从 editor、create 的调用处定位。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = state == null ? getIntent().getLongExtra("id", 0) : state.getLong("id");
        if (id > 0) {
            editor();
            if (state != null && state.getBoolean("exportInterrupted")) {
                android.widget.Toast.makeText(this, "导出已中断。如已保存，可在档案中查看。", android.widget.Toast.LENGTH_LONG).show();
            }
        } else {
            title("新建影像故事");
            status.setText("先选照片数量模板，再组合海报排版和视觉风格。");
            action("选择照片模板和排版", this::create);
            if (state == null) create();
        }
    }

    /** 进入前台后绑定导出服务，让编辑界面接收正在执行的任务进度。 */
    @Override protected void onStart() {
        super.onStart();
        bound = bindService(new Intent(this, ExportService.class), exportConnection, BIND_AUTO_CREATE);
    }

    /** 页面离开前台时解除绑定，后台导出由服务继续管理。 */
    @Override protected void onStop() {
        if (bound) unbindService(exportConnection);
        if (exporting) status.setText("已离开导出页面，未提交任务将取消");
        bound = false;
        exporter = null;
        super.onStop();
    }

    /** 把 id、exportInterrupted 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong("id", id);
        state.putBoolean("exportInterrupted", exporting);
        super.onSaveInstanceState(state);
    }

    /** 销毁时取消后台请求，取消后由父页面释放当前界面。 */
    @Override protected void onDestroy() {
        if (rendering != null) rendering.cancel();
        clearPreview();
        super.onDestroy();
    }

    /** 根据启动参数区分记忆事件、单独选片和回访对照，再用本次来源建立草稿。 */
    private void create() {
        long event = getIntent().getLongExtra("event", 0);
        long[] pair = getIntent().getLongArrayExtra("pair");
        if (pair != null && pair.length == 2) {
            run(() -> List.of(stores.media.photo(pair[0]), stores.media.photo(pair[1])),
                    photos -> confirmNew(event, "PAIR", photos));
            return;
        }
        long[] ids = getIntent().getLongArrayExtra("selection");
        String preset = getIntent().getStringExtra("template");
        if (preset != null) {
            pickFor(StoryTemplate.valueOf(preset));
            return;
        }
        StoryTemplate[] options = Arrays.stream(StoryTemplate.values())
                .filter(t -> ids == null || t.accepts(ids.length)).toArray(StoryTemplate[]::new);
        new AlertDialog.Builder(this).setTitle(ids == null ? "选择选片数量" : "已选 " + ids.length + " 张 · 调整选片数量")
                .setItems(Arrays.stream(options).map(StoryTemplate::label).toArray(String[]::new), (dialog, which) -> {
                    StoryTemplate template = options[which];
                    if (ids != null) run(() -> stores.media.selection(ids), photos -> confirmNew(0, template.name(), photos));
                    else if (event > 0) run(() -> stores.memories.photos(event), photos -> {
                        if (photos.size() < template.min) status.setText("这个事件的照片不足，请添加照片或改用时间轴。");
                        else confirmNew(event, template.name(), photos);
                    });
                    else pickFor(template);
                }).show();
    }

    /** 把选择的照片交给指定故事编辑流程。 */
    private void pickFor(StoryTemplate template) {
        run(() -> stores.memories.selectable(), photos -> {
            if (photos.size() < template.min) {
                status.setText(getString(R.string.story_needs, template.label()));
                return;
            }
            EventDialogs.photos(this, template.label(), photos, template.min, template.max,
                    selected -> confirmNew(0, template.name(), selected));
        });
    }

    /** 确认所选素材和模板后创建新故事。 */
    private void confirmNew(long event, String template, List<Photo> photos) {
        run(() -> event > 0 ? stores.memories.get(event).title() : "我的影像故事", initial ->
                textInput("故事标题", initial, 80,
                        event > 0 ? "从事件按拍摄时间分段选片，优先选珍藏照片，可在草稿中换片。"
                                : "保存一份应用内副本用于编辑。卸载应用可能丢失副本。",
                        name -> {
                            enableActions(false);
                            run(() -> stores.stories.create(event, name, template, photos), saved -> {
                                id = saved;
                                editor();
                            });
                        }));
    }

    /** 把当前视频的预览、选段滑块和成品类型装进同一编辑区域。 */
    private void editor() {
        status.setText("正在读取草稿…");
        run(() -> stores.stories.get(id), saved -> {
            story = saved;
            title(saved.title());
            var layout = getLayoutInflater().inflate(R.layout.view_story_editor, body, false);
            clearPreview();
            preview = layout.findViewById(R.id.story_preview);
            RecyclerView grid = layout.findViewById(R.id.story_photos);
            PhotoGrid gridAdapter = new PhotoGrid(grid, Math.max(3, saved.items().size()),
                    photo -> itemMenu(position(photo.id())), photo -> (position(photo.id()) + 1) + " · " + photo.name());
            gridAdapter.replace(saved.items().stream().map(Story.Item::photo).collect(Collectors.toList()));
            enableDrag(grid, gridAdapter);
            content(layout);
            clearActions();
            action("编辑故事", this::storyMenu);
            action("导出 / 分享", this::exportMenu);
            showPreview(saved);
        });
    }

    /** 把拖动回调接到照片列表，松手后同步故事照片顺序和预览。仍在显示这条记录时才接受点击，回收中的行没有有效位置。 */
    private void enableDrag(RecyclerView grid, PhotoGrid photos) {
        int directions = ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT | ItemTouchHelper.UP | ItemTouchHelper.DOWN;
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(directions, 0) {
            private boolean moved;

            /** 根据卡片类型决定允许的拖动和滑动方向。 */
            @Override public int getMovementFlags(RecyclerView list, RecyclerView.ViewHolder item) {
                return saving || exporting ? 0 : super.getMovementFlags(list, item);
            }

            /** 拖动时按两个列表位置更新顺序并通知适配器。 */
            @Override public boolean onMove(RecyclerView list, RecyclerView.ViewHolder current, RecyclerView.ViewHolder target) {
                int from = current.getBindingAdapterPosition(), to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
                photos.move(from, to);
                moved = true;
                return true;
            }

            /** 手指松开时结束卡片移动并提交本次排序结果。 */
            @Override public void clearView(RecyclerView list, RecyclerView.ViewHolder holder) {
                super.clearView(list, holder);
                if (!moved) return;
                moved = false;
                List<Story.Item> order = photos.order().stream().map(photo -> story.items().get(position(photo.id())))
                        .collect(Collectors.toList());
                save(story.title(), story.template(), order);
            }

            /** 这里仅处理拖动排序，接口要求的侧滑回调留空。 */
            @Override public void onSwiped(RecyclerView.ViewHolder item, int direction) { }
        }).attachToRecyclerView(grid);
    }
    /** 把当前选中照片映射到对应位置。 */
    private int position(long photo) {
        for (int i = 0; i < story.items().size(); i++) if (story.items().get(i).photo().id() == photo) return i;
        throw new IllegalArgumentException("草稿照片已更新");
    }

    /** 绘制并展示当前编辑结果的预览。后台结果到达时如果页面已经关闭，就跳过本次界面更新。 */
    private void showPreview(Story snapshot) {
        if (rendering != null) rendering.cancel();
        CancellationSignal signal = new CancellationSignal();
        rendering = signal;
        status.setText("正在生成预览…");
        stores.io.execute(() -> {
            try {
                Bitmap image = new StoryRenderer(stores.app).render(snapshot, 1280, signal);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || signal.isCanceled()) { image.recycle(); return; }
                    clearPreview();
                    previewBitmap = image;
                    preview.setImageBitmap(image);
                    status.setText(getString(R.string.story_saved, PosterLayout.valueOf(snapshot.posterLayout()).title,
                            snapshot.items().size()) + " · " + VisualStyle.valueOf(snapshot.visualStyle()).title);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (!isDestroyed() && !signal.isCanceled()) status.setText(errorMessage(error));
                });
            }
        });
    }

    /** 清掉上一个预览结果避免画面复用。 */
    private void clearPreview() {
        if (preview != null) preview.setImageDrawable(null);
        if (previewBitmap != null) previewBitmap.recycle();
        previewBitmap = null;
    }

    /** 以整份草稿作为操作对象展示模板、风格和存档选项，区别于单张照片的编辑菜单。 */
    private void storyMenu() {
        new AlertDialog.Builder(this).setTitle("编辑故事")
                .setItems(new String[]{"修改标题", "照片数量模板", "海报排版", "视觉风格", "增补照片"}, (dialog, which) -> {
                    if (which == 0) textInput("故事标题", story.title(), 80, null,
                            text -> save(text, story.template(), story.items()));
                    if (which == 1) {
                        int count = story.items().size();
                        if (!"TIMELINE".equals(story.template())) save(story.title(), "TIMELINE", story.items());
                        else if (count == 2) save(story.title(), "PAIR", story.items());
                        else if (count == 4) save(story.title(), "GRID4", story.items());
                        else status.setText("双图选片需要 2 张，四张选片需要 4 张；海报排版可单独选择");
                    }
                    if (which == 2) choosePosterLayout();
                    if (which == 3) chooseVisualStyle();
                    if (which == 4) add();
                }).show();
    }

    /** 展示可用的海报布局并应用本次选择。 */
    private void choosePosterLayout() {
        PosterLayout[] values = PosterLayout.values();
        String[] labels = java.util.Arrays.stream(values).map(value -> value.title).toArray(String[]::new);
        ChoiceSheet.show(this, "海报排版", labels, PosterLayout.valueOf(story.posterLayout()).ordinal(), at -> {
            Story updated = new Story(id, story.event(), story.title(), story.template(), values[at].name(), story.visualStyle(), story.items());
            save(updated);
        });
    }

    /** 列出故事的配色与视觉选项，写入正在编辑的参数并重绘预览。 */
    private void chooseVisualStyle() {
        VisualStyle[] values = VisualStyle.values();
        String[] labels = java.util.Arrays.stream(values).map(value -> value.title).toArray(String[]::new);
        ChoiceSheet.show(this, "视觉风格", labels, VisualStyle.valueOf(story.visualStyle()).ordinal(), at -> {
            Story updated = new Story(id, story.event(), story.title(), story.template(), story.posterLayout(), values[at].name(), story.items());
            save(updated);
        });
    }

    /** 把当前选中的照片序号保留给后续裁切、移动或更换操作，避免把修改写到其他照片。 */
    private void itemMenu(int position) {
        if (saving || exporting) return;
        Story.Item item = story.items().get(position);
        String[] options = {"编辑说明", "顺时针旋转 90°", "裁剪照片", "更换照片", "前移", "后移", "移出草稿"};
        new AlertDialog.Builder(this).setTitle("编辑第 " + (position + 1) + " 张").setItems(options, (dialog, which) -> {
            switch (which) {
                case 0 -> textInput("照片说明", item.caption(), 120, null,
                        text -> replace(position, new Story.Item(item.photo(), text, item.edit())));
                case 1 -> replace(position, new Story.Item(item.photo(), item.caption(), item.edit().rotate()));
                case 2 -> crop(position, item);
                case 3 -> selectNew(1, photos -> replace(position, asItem(photos.get(0))));
                case 4 -> move(position, position - 1);
                case 5 -> move(position, position + 1);
                case 6 -> {
                    if (story.items().size() <= StoryTemplate.valueOf(story.template()).min) {
                        status.setText("请保留模板所需的照片数量");
                        return;
                    }
                    List<Story.Item> copy = new ArrayList<>(story.items());
                    copy.remove(position);
                    save(story.title(), story.template(), copy);
                }
                default -> throw new AssertionError(which);
            }
        }).show();
    }

    /** 保存用户选择的取景和裁切范围。绘制结束后在 finally 中释放本次生成的中间位图。 */
    private void crop(int position, Story.Item item) {
        run(() -> {
            Bitmap input = PhotoBitmaps.decode(getContentResolver(), item.photo().uri(getFilesDir()), 920);
            if (item.edit().rotation() == 0) return input;
            Matrix matrix = new Matrix();
            matrix.postRotate(item.edit().rotation());
            try { return Bitmap.createBitmap(input, 0, 0, input.getWidth(), input.getHeight(), matrix, true); }
            finally { input.recycle(); }
        }, bitmap -> {
            CropView crop = new CropView(this, bitmap, item.edit());
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle("拖动选择裁剪区域").setView(crop)
                    .setNegativeButton("取消", null).setNeutralButton("还原裁剪", (d, button) ->
                            replace(position, new Story.Item(item.photo(), item.caption(),
                                    new Story.Edit(item.edit().rotation(), 0, 0, 1, 1))))
                    .setPositiveButton("应用", (d, button) -> replace(position, new Story.Item(item.photo(), item.caption(), crop.edit())))
                    .create();
            dialog.setOnDismissListener(d -> bitmap.recycle());
            dialog.show();
        });
    }

    /** 把拖动的照片放到目标位置。 */
    private void move(int from, int to) {
        if (to < 0 || to >= story.items().size()) return;
        List<Story.Item> ordered = new ArrayList<>(story.items());
        Collections.swap(ordered, from, to);
        save(story.title(), story.template(), ordered);
    }

    /** 先根据当前模板的张数上限算出剩余位置，再决定还能加入哪些照片。 */
    private void add() {
        int max = StoryTemplate.valueOf(story.template()).max;
        if (story.items().size() >= max) {
            status.setText("当前模板的照片槽位已满");
            return;
        }
        selectNew(max - story.items().size(), photos -> {
            List<Story.Item> items = new ArrayList<>(story.items());
            for (Photo photo : photos) items.add(asItem(photo));
            save(story.title(), story.template(), items);
        });
    }

    /** 让新增素材成为当前编辑目标，同步更新选片和预览区。 */
    private void selectNew(int max, java.util.function.Consumer<List<Photo>> selected) {
        run(() -> stores.memories.selectable(), available -> {
            List<Photo> choices = available.stream().filter(photo -> story.items().stream()
                    .noneMatch(item -> item.photo().id() == photo.id())).collect(Collectors.toList());
            EventDialogs.photos(this, "选择替换或增补的照片", choices, max, chosen ->
                    new AlertDialog.Builder(this).setTitle("保存素材副本？").setNegativeButton("取消", null)
                            .setPositiveButton("继续", (dialog, which) -> selected.accept(chosen)).show());
        });
    }

    /** 将记录转换成预览或列表可绑定的条目。 */
    private static Story.Item asItem(Photo photo) { return new Story.Item(photo, "", Story.Edit.original()); }

    /** 用新一批结果替换界面原有记录。 */
    private void replace(int position, Story.Item item) {
        List<Story.Item> items = new ArrayList<>(story.items());
        items.set(position, item);
        save(story.title(), story.template(), items);
    }

    /** 草稿正在写入或导出时先返回，固定这一轮的编辑内容再保存。进入后续操作前先取得保存成功的草稿。 */
    private void save(String name, String template, List<Story.Item> items) {
        if (saving || exporting) return;
        Story updated = new Story(id, story.event(), name, template, story.posterLayout(), story.visualStyle(), items);
        save(updated);
    }

    /** 草稿正在写入或导出时先返回，固定这一轮的编辑内容再保存。进入后续操作前先取得保存成功的草稿。 */
    private void save(Story updated) {
        if (saving || exporting) return;
        saving = true;
        enableActions(false);
        run(() -> stores.stories.save(updated), ignored -> { saving = false; editor(); }, error -> {
            saving = false;
            enableActions(true);
            status.setText(errorMessage(error));
        });
    }

    /** 配置文字输入框的初始值与输入限制。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
    private void textInput(String heading, String initial, int limit, String note, java.util.function.Consumer<String> next) {
        EditText field = new EditText(this);
        field.setText(initial);
        boolean caption = limit == 120;
        field.setSingleLine(!caption);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(heading).setMessage(note).setView(field)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = field.getText().toString().trim();
            if (!caption && text.isEmpty() || text.codePointCount(0, text.length()) > limit) {
                field.setError(caption ? "说明最多 120 字" : "标题须包含 1–80 字");
            } else {
                dialog.dismiss();
                next.accept(text);
            }
        }));
        dialog.show();
    }

    /** 列出当前成品可用的输出格式。 */
    private void exportMenu() {
        if (exporting || exporter == null) return;
        new AlertDialog.Builder(this).setTitle("导出到系统相册")
                .setItems(new String[]{"JPEG 照片", "PNG 图片"}, (dialog, which) -> export(which == 1)).show();
    }

    /** 先确认页面已取得导出服务接口，再把当前草稿和结果回调交给服务。后台结果到达时如果页面已经关闭，就跳过本次界面更新。 */
    private void export(boolean png) {
        ExportService.LocalBinder service = exporter;
        if (service == null) return;
        exporting = true;
        enableActions(false);
        status.setText("正在渲染并写入系统相册…");
        var cancel = action("取消导出", service::cancel);
        service.export(id, png, result -> {
            exporting = false;
            if (isFinishing() || isDestroyed()) return;
            removeAction(cancel);
            enableActions(true);
            status.setText(result.indexed() ? "作品已保存到系统相册和档案" : "作品已保存到系统相册，档案索引待重试");
            stores.inbox.add(com.memoframe.app.revisit.LocalInbox.CREATION, "故事导出完成",
                    result.indexed() ? "故事作品已保存到系统相册和作品档案。" : "故事作品已保存到系统相册。",
                    "archive", "story-export:" + id + ":" + result.uri());
            if (!result.indexed()) action("重试登记到档案", () -> run(() -> {
                stores.stories.recordExport(id, result.uri(), result.mime());
                return true;
            }, indexed -> { status.setText("已登记到档案"); editor(); }));
            action("分享这张作品", () -> StoryExport.share(this, result.uri(), result.mime()));
        }, error -> {
            exporting = false;
            if (isFinishing() || isDestroyed()) return;
            removeAction(cancel);
            enableActions(true);
            status.setText(errorMessage(error));
        });
    }
}
