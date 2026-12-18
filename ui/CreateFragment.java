package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import com.bumptech.glide.Glide;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.story.StoryTemplate;

public final class CreateFragment extends Fragment {
    public CreateFragment() { super(R.layout.fragment_create); }

    @Override public void onViewCreated(View root, Bundle state) {
        Glide.with(this).load("file:///android_asset/demo/coast.jpg").centerCrop()
                .into((ImageView) root.findViewById(R.id.create_cover));
        root.findViewById(R.id.archive).setOnClickListener(view -> startActivity(ArchiveActivity.open(requireContext())));
        root.findViewById(R.id.magazine).setOnClickListener(view -> startActivity(MagazineActivity.open(requireContext())));
        UiMotion.press(root.findViewById(R.id.magazine));
        root.findViewById(R.id.photo_advice).setOnClickListener(v->startActivity(new android.content.Intent(requireContext(),PhotoAdviceActivity.class)));
        template(root, R.id.pair, StoryTemplate.PAIR, "coast", "shore");
        template(root, R.id.grid4, StoryTemplate.GRID4, "street", "tea", "shore", "coast");
        template(root, R.id.timeline, StoryTemplate.TIMELINE, "tea", "street");
    }

    private void template(View root, int id, StoryTemplate template, String... samples) {
        View card = root.findViewById(id);
        UiMotion.press(card);
        card.setContentDescription(template.label());
        card.setOnClickListener(view -> startActivity(StoryActivity.create(requireContext(), 0)
                .putExtra("template", template.name())));
        ((TextView) card.findViewById(R.id.template_name)).setText(template.title);
        ((TextView) card.findViewById(R.id.template_count)).setText(template.countLabel());
        if (template == StoryTemplate.PAIR) {
            card.findViewById(R.id.second_strip).setVisibility(View.GONE);
            int pad = Math.round(12 * getResources().getDisplayMetrics().density);
            card.findViewById(R.id.slots).setPadding(0, pad, 0, pad);
        } else if (template == StoryTemplate.TIMELINE) {
            card.findViewById(R.id.slot2).setVisibility(View.GONE);
            card.findViewById(R.id.slot4).setVisibility(View.GONE);
        }
        int[] slots = {R.id.slot1, R.id.slot2, R.id.slot3, R.id.slot4};
        for (int i = 0; i < samples.length; i++) {
            Glide.with(this).load("file:///android_asset/demo/" + samples[i] + ".jpg")
                    .centerCrop().into((ImageView) card.findViewById(slots[template == StoryTemplate.TIMELINE ? i * 2 : i]));
        }
    }

    @Override public void onResume() {
        super.onResume();
        View root = requireView();
        Stores stores = Stores.get(requireContext());
        stores.io.execute(() -> {
            try {
                var drafts = stores.stories.drafts();
                root.post(() -> {
                    if (getView() != root) return;
                    TextView status = root.findViewById(R.id.detail);
                    status.setText(drafts.isEmpty() ? "最近草稿" : "最近草稿  ·  " + drafts.size());
                    status.setVisibility(View.VISIBLE);
                    Links links = new Links(requireContext());
                    for (var draft : drafts) links.add(draft.title(), StoryTemplate.valueOf(draft.template()).title, draft.cover(),
                            () -> startActivity(StoryActivity.edit(requireContext(), draft.id())));
                    FrameLayout body = root.findViewById(R.id.body);
                    body.removeAllViews();
                    ImageView cover = root.findViewById(R.id.create_cover);
                    if (!drafts.isEmpty() && drafts.get(0).cover() != null) PhotoGrid.show(cover, drafts.get(0).cover());
                    else Glide.with(this).load("file:///android_asset/demo/coast.jpg").centerCrop().into(cover);
                    if (drafts.isEmpty()) {
                        TextView empty = new TextView(requireContext());
                        empty.setText("创建的故事会保存在这里");
                        empty.setTextColor(requireContext().getColor(R.color.timeline_muted));
                        empty.setTextSize(15);
                        empty.setPadding(0, 16, 0, 16);
                        body.addView(empty);
                    } else {
                        body.addView(links.view);
                    }
                });
            } catch (Exception error) {
                root.post(() -> {
                    if (getView() != root) return;
                    TextView status = root.findViewById(R.id.detail);
                    status.setVisibility(View.VISIBLE);
                    status.setText(ToolActivity.errorMessage(error));
                });
            }
        });
    }
}
