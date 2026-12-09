package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.memoframe.app.R;
import com.memoframe.app.story.StoryExport;
import com.memoframe.app.story.StoryStore;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public final class ArchiveActivity extends ToolActivity {
    private final int[] tabs = {R.id.archive_all, R.id.archive_drafts, R.id.archive_published};
    private Archive archive;
    private View panel;
    private TextView empty;
    private ArchiveAdapter cards;
    private int selected;

    public static Intent open(Context context) { return new Intent(context, ArchiveActivity.class); }

    private record Archive(List<StoryStore.Draft> drafts, List<StoryStore.Export> exports) {}

    private record Card(long id, boolean draft, String title, String badge, String note, Uri cover,
                        StoryStore.Export output) {}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title(getString(R.string.archive_title));
        selected = state == null ? 0 : state.getInt("selected");
        panel = getLayoutInflater().inflate(R.layout.view_archive, body, false);
        empty = panel.findViewById(R.id.archive_empty);
        cards = new ArchiveAdapter();
        RecyclerView grid = panel.findViewById(R.id.archive_grid);
        grid.setLayoutManager(new GridLayoutManager(this, getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2));
        grid.setAdapter(cards);
        for (int i = 0; i < tabs.length; i++) {
            final int tab = i;
            panel.findViewById(tabs[i]).setOnClickListener(view -> {
                selected = tab;
                showArchive();
            });
        }
        content(panel);
        showArchive();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("selected", selected);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        status.setText("正在读取档案…");
        run(() -> new Archive(stores.stories.drafts(), stores.stories.exports()), result -> {
            archive = result;
            status.setText(getString(R.string.archive_counts, result.drafts().size(), result.exports().size()));
            showArchive();
        });
    }

    private void showArchive() {
        for (int i = 0; i < tabs.length; i++) panel.findViewById(tabs[i]).setSelected(i == selected);
        if (archive == null) return;
        List<Card> result = new ArrayList<>();
        if (selected != 2) {
            for (var draft : archive.drafts()) {
                Uri cover = draft.cover() == null ? null : draft.cover().uri(getFilesDir());
                result.add(new Card(draft.id(), true, draft.title(), "草稿 · " + ("PAIR".equals(draft.template()) ? "双图" : "时间轴"),
                        day(draft.updated()), cover, null));
            }
        }
        if (selected != 1) {
            for (var export : archive.exports()) result.add(new Card(export.id(), false, export.title(),
                    "作品 · " + ("image/png".equals(export.mime()) ? "PNG" : "JPEG"), day(export.created()), export.uri(), export));
        }
        cards.submitList(result);
        empty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(switch (selected) {
            case 1 -> R.string.archive_no_drafts;
            case 2 -> R.string.archive_no_exports;
            default -> R.string.archive_empty;
        });
        actions.removeAllViews();
        if (archive.drafts().isEmpty() && selected != 2) action(getString(R.string.archive_new_story),
                () -> startActivity(StoryActivity.create(this, 0)));
    }

    private void openExport(StoryStore.Export export) {
        run(() -> {
            try (var input = getContentResolver().openInputStream(export.uri())) { return input != null; }
            catch (IOException | SecurityException removed) { return false; }
        }, exists -> {
            if (!exists) {
                status.setText("此作品已移出系统相册。可以从原草稿再次导出。");
                if (export.story() > 0) new AlertDialog.Builder(this).setTitle("重新打开原草稿？")
                        .setPositiveButton("打开草稿", (dialog, which) -> startActivity(StoryActivity.edit(this, export.story())))
                        .setNegativeButton("取消", null).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle(export.title()).setItems(
                    new String[]{"查看作品", "分享作品"}, (dialog, which) -> {
                        if (which == 1) StoryExport.share(this, export.uri(), export.mime());
                        else {
                            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(export.uri(), export.mime())
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try { startActivity(view); }
                            catch (android.content.ActivityNotFoundException noViewer) { status.setText("未找到可查看该图片的应用"); }
                        }
                    }).show();
        });
    }

    private static String day(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString();
    }

    private final class ArchiveAdapter extends ListAdapter<Card, Holder> {
        ArchiveAdapter() {
            super(new DiffUtil.ItemCallback<>() {
                @Override public boolean areItemsTheSame(Card a, Card b) { return a.id() == b.id() && a.draft() == b.draft(); }
                @Override public boolean areContentsTheSame(Card a, Card b) { return a.equals(b); }
            });
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_archive, parent, false));
        }

        @Override public void onBindViewHolder(Holder holder, int position) {
            Card card = getItem(position);
            holder.badge.setText(card.badge());
            holder.title.setText(card.title());
            holder.note.setText(card.note());
            Glide.with(holder.cover).load(card.cover()).centerCrop().placeholder(R.color.surface_variant)
                    .error(R.color.surface_variant).diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true)
                    .into(holder.cover);
            holder.itemView.setOnClickListener(view -> {
                if (card.draft()) startActivity(StoryActivity.edit(ArchiveActivity.this, card.id()));
                else openExport(card.output());
            });
        }

        @Override public void onViewRecycled(Holder holder) { Glide.with(holder.cover).clear(holder.cover); }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final ImageView cover;
        final TextView title, note, badge;

        Holder(View view) {
            super(view);
            cover = view.findViewById(R.id.archive_cover);
            title = view.findViewById(R.id.archive_name);
            note = view.findViewById(R.id.archive_note);
            badge = view.findViewById(R.id.archive_badge);
        }
    }
}
