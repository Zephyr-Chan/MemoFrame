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

/** 连接创作模板、素材预览与作品档案，按用户选择打开编辑器。 */
public final class CreateFragment extends Fragment {
    /** 把 fragment_create.xml 交给父类，系统创建 Fragment 的视图时就按这份布局加载。 */
    public CreateFragment() { super(R.layout.fragment_create); }

    /** 在视图创建后连接连接创作模板、素材预览与作品档案的操作入口。具体入口见 template。 */
    @Override public void onViewCreated(View root, Bundle state) {
        root.findViewById(R.id.journal_feature).setOnClickListener(v->startActivity(new android.content.Intent(requireContext(),YearJournalActivity.class)));
        root.findViewById(R.id.editorial).setOnClickListener(v->startActivity(new android.content.Intent(requireContext(),EditorialActivity.class)));
        root.findViewById(R.id.motion_studio).setOnClickListener(v->startActivity(new android.content.Intent(requireContext(),MotionStudioActivity.class)));
        Glide.with(this).load("file:///android_asset/demo/coast.jpg").into((ImageView)root.findViewById(R.id.journal_photo));
        Glide.with(this).load("file:///android_asset/demo/coast.jpg").circleCrop().into((ImageView)root.findViewById(R.id.vinyl));
        Glide.with(this).load("file:///android_asset/demo/night.jpg").centerCrop()
                .into((ImageView) root.findViewById(R.id.motion_preview));
        Glide.with(this).load("file:///android_asset/demo/tea.jpg").centerCrop()
                .into((ImageView) root.findViewById(R.id.print_preview));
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

    /** 从模板信息生成入口卡片，点击时检查当前素材是否满足选片要求。 */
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

    /** 页面恢复时重新核对作品档案和创作模板。 */
    @Override public void onResume() {
        super.onResume();
        View root = requireView();
        Stores stores = Stores.get(requireContext());
        record Preview(java.util.List<com.memoframe.app.story.StoryStore.Draft> drafts,
                       java.util.List<com.memoframe.app.media.Photo> covers) {}
        ScreenTasks.run(this, () -> new Preview(stores.stories.drafts(), stores.media.creationCovers()), preview -> {
            var drafts = preview.drafts();
            var covers = preview.covers();
            if(!covers.isEmpty()){
                ((TextView)root.findViewById(R.id.issue_year)).setText("VOL.   " + covers.get(0).date().getYear());
                if (covers.size() > 1) PhotoGrid.show(root.findViewById(R.id.print_preview), covers.get(0));
                PhotoGrid.show(root.findViewById(R.id.journal_photo),covers.get(0));
                Glide.with(this).load(covers.get(0).uri(requireContext().getFilesDir())).circleCrop().into((ImageView)root.findViewById(R.id.vinyl));
                if (covers.size() > 1) PhotoGrid.show(root.findViewById(R.id.create_cover), covers.get(covers.size()-1));
            }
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
            else if(covers.isEmpty())Glide.with(this).load("file:///android_asset/demo/coast.jpg").centerCrop().into(cover);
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
        }, error -> {
            TextView status = root.findViewById(R.id.detail);
            status.setVisibility(View.VISIBLE);
            status.setText(ScreenTasks.errorMessage(error));
        });
    }
}
