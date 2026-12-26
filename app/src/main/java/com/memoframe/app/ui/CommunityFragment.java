package com.memoframe.app.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.RadioGroup;
import android.widget.ImageView;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;

import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.social.SocialStore;
import java.util.ArrayList;
import java.util.List;
import static com.memoframe.app.ui.PhotoViews.*;

public final class CommunityFragment extends Fragment {
    private Stores stores;
    private String scope="all";
    private String keyword = "";
    private int generation;
    private boolean loading;
    private TextView status;
    private Feed feed;
    public CommunityFragment() {super(R.layout.fragment_community);}
    @Override public void onViewCreated(View root,Bundle state) {
        stores=Stores.get(requireContext());
        scope=state==null?requireActivity().getIntent().getStringExtra("community_scope"):state.getString("scope","all");
        if(scope==null)scope="all";
        keyword = state == null ? "" : state.getString("keyword", "");
        root.findViewById(R.id.community_search).setOnClickListener(v -> search());
        status=root.findViewById(R.id.community_status);
        RecyclerView list=root.findViewById(R.id.community_feed);
        list.setLayoutManager(new androidx.recyclerview.widget.StaggeredGridLayoutManager(2, RecyclerView.VERTICAL));
        list.setItemAnimator(null);feed=new Feed();list.setAdapter(feed);
        RadioGroup tabs=root.findViewById(R.id.community_tabs);
        tabs.check("mine".equals(scope)?R.id.community_mine:"friend".equals(scope)?R.id.community_friend:R.id.community_all);
        tabs.setOnCheckedChangeListener((group,id)->{
            list.scrollToPosition(0);
            scope=id==R.id.community_mine?"mine":id==R.id.community_friend?"friend":"all";load(true);
        });
        root.findViewById(R.id.community_compose).setOnClickListener(v->startActivity(new Intent(requireContext(),SocialComposeActivity.class)));
        root.findViewById(R.id.community_profile).setOnClickListener(v->startActivity(new Intent(requireContext(),AccountActivity.class)));
        root.findViewById(R.id.community_online).setOnClickListener(v->startActivity(new Intent(requireContext(),OnlineCommunityActivity.class)));
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if (dy > 0 && !loading && !view.canScrollVertically(1)
                        && root.findViewById(R.id.community_more).getVisibility() == View.VISIBLE) load(false);
            }
        });
        root.findViewById(R.id.community_more).setOnClickListener(v->{if(!loading)load(false);});
        root.findViewById(R.id.community_examples).setOnClickListener(v->{
            if(loading)return;
            ChoiceSheet.show(requireContext(),"社群示例",new String[]{"添加／恢复示例","移除全部演示动态"},-1,at->examples(at==0));
        });
    }
    @Override public void onResume(){
        super.onResume();
        if(getView()==null)return;
        var client=new com.memoframe.app.social.CommunityClient(requireContext());
        var entry=(TextView)getView().findViewById(R.id.community_online);
        entry.setText(client.signedIn() ? "在线 · " + client.name() + "  ›" : "登录与好友  ›");
        TextView inbox = getView().findViewById(R.id.community_notifications);
        inbox.setVisibility(client.signedIn() ? View.VISIBLE : View.GONE);
        inbox.setOnClickListener(v -> startActivity(new Intent(requireContext(), OnlineCommunityActivity.class)
                .putExtra("inbox", true)));
        if (client.signedIn()) {
            String session = client.id();
            ScreenTasks.run(this, () -> {
                var items = client.request("GET", "/notifications", null).getJSONArray("items");
                int unread = 0;
                for (int i = 0; i < items.length(); i++) if (items.getJSONObject(i).optInt("read") == 0) unread++;
                return unread;
            }, unread -> {
                if (session.equals(client.id())) inbox.setText(unread > 0 ? "通知 · " + unread : "通知");
            }, error -> inbox.setText("通知"));
        }
        var albums=getView().findViewById(R.id.community_albums);
        albums.setVisibility(client.signedIn()?View.VISIBLE:View.GONE);
        albums.setOnClickListener(v->startActivity(new Intent(requireContext(),SharedAlbumActivity.class)));
        var list = (RecyclerView) getView().findViewById(R.id.community_feed);
        var manager = list.getLayoutManager();
        var position = feed.posts.isEmpty() ? null : manager.onSaveInstanceState();
        load(true, position);
    }
    @Override public void onSaveInstanceState(Bundle state) {super.onSaveInstanceState(state);state.putString("scope",scope);state.putString("keyword",keyword);}
    private void search() {
        var input = new android.widget.EditText(requireContext());
        input.setHint("作者、文字或地点");
        input.setSingleLine();
        input.setText(keyword);
        input.setSelection(keyword.length());
        new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("搜索本机动态")
                .setView(input).setNegativeButton("取消", null)
                .setNeutralButton("清空", (dialog, which) -> applyQuery(""))
                .setPositiveButton("搜索", (dialog, which) -> applyQuery(input.getText().toString().trim())).show();
    }

    private void applyQuery(String value) {
        keyword = value;
        load(true);
    }

    private void load(boolean reset) {
        load(reset, null);
    }

    private void load(boolean reset, android.os.Parcelable position) {
        View root=getView();if(root==null)return;
        int token=++generation;String chosen=scope;loading=true;
        String query = keyword;
        int loaded = feed.posts.size();
        long before=reset||feed.posts.isEmpty()?0:feed.posts.get(feed.posts.size()-1).id();
        if(reset && position == null){feed.posts.clear();feed.notifyDataSetChanged();status.setText("正在读取动态…");root.findViewById(R.id.community_more).setVisibility(View.GONE);}
        ScreenTasks.run(this, () -> {
            if (!stores.preferences.getBoolean("social_examples_initialized", false)) stores.socialExamples.add();
            var result = new ArrayList<SocialStore.Post>(stores.social.feed(chosen, before, query));
            while (position != null && result.size() < loaded && result.size() % 30 == 0 && !result.isEmpty()) {
                var next = stores.social.feed(chosen, result.get(result.size()-1).id(), query);
                result.addAll(next);
                if (next.size() < 30) break;
            }
            return result;
        }, posts -> {
            if (token != generation) return;
            loading = false;
            if (reset) feed.posts.clear();
            feed.posts.addAll(posts);
            feed.notifyDataSetChanged();
            if (position != null) {
                RecyclerView list = root.findViewById(R.id.community_feed);
                list.getLayoutManager().onRestoreInstanceState(position);
            }
            root.findViewById(R.id.community_more).setVisibility(!posts.isEmpty() && posts.size() % 30 == 0 ? View.VISIBLE : View.GONE);
            status.setOnClickListener(query.isEmpty() ? null : v -> applyQuery(""));
            status.setText(!query.isBlank() ? (feed.posts.isEmpty() ? "未找到" : "搜索") + "「"
                    + android.text.TextUtils.ellipsize(query, status.getPaint(), dp(requireContext(), 150),
                            android.text.TextUtils.TruncateAt.END) + "」  ·  清除 ×" : feed.posts.isEmpty() ? switch (chosen) {
                case "friend" -> "本机暂无好友动态，可在在线社群查看好友分享。";
                case "mine" -> "写下日常，挑几张照片，留下第一条动态。";
                default -> "这里还很安静，点右上角 ＋ 写一条动态。";
            } : posts.stream().anyMatch(SocialStore.Post::demo) ? "本机动态   ·   含演示内容"
                    : "mine".equals(chosen) ? "自己的记录 · 包含仅自己可见的动态" : "照片与文字，都留在这台设备上");
        }, error -> {
            if (token == generation) loadFailed(error);
        });
    }

    private void loadFailed(Exception error) {
        loading = false;
        status.setText(ScreenTasks.errorMessage(error));
    }

    private void examples(boolean add) {
        loading = true;
        ++generation;
        status.setText(add ? "正在准备社群示例…" : "正在移除演示动态…");
        ScreenTasks.run(this, () -> {
            if (add) stores.socialExamples.add();
            else stores.socialExamples.remove();
            return null;
        }, ignored -> load(true), this::loadFailed);
    }

    private static TextView metric(LinearLayout row) {
        var button = addAction(row.getContext(), row);
        button.setTextSize(13);
        button.setBackgroundResource(android.R.drawable.list_selector_background);
        button.setLayoutParams(new LinearLayout.LayoutParams(0, dp(row.getContext(), 44), 1));
        return button;
    }

    private final class Feed extends RecyclerView.Adapter<Card> {
        final List<SocialStore.Post> posts=new ArrayList<>();
        @Override public Card onCreateViewHolder(ViewGroup parent,int type) {
            var c=parent.getContext();LinearLayout card=column(c);
            card.setBackground(roundedBackground(c,0xffffffff,16));
            card.setClipToOutline(true);
            var params=new RecyclerView.LayoutParams(-1,-2);params.setMargins(dp(c,4),dp(c,4),dp(c,4),dp(c,9));
            card.setLayoutParams(params);
            ImageView image=new ImageView(c);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackgroundColor(0xfff4f4f4);card.addView(image,new LinearLayout.LayoutParams(-1,dp(c,178)));
            LinearLayout author=new LinearLayout(c);author.setGravity(android.view.Gravity.CENTER_VERTICAL);
            author.setPadding(dp(c,10),dp(c,7),dp(c,10),0);
            ImageView avatar=new ImageView(c);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setBackground(roundedBackground(c,0xffeeebf3,12));
            avatar.setClipToOutline(true);
            author.addView(avatar,new LinearLayout.LayoutParams(dp(c,23),dp(c,23)));
            TextView who=text(c,"",12,0xff424453);
            who.setPadding(dp(c,6),0,0,0);
            who.setSingleLine();
            who.setEllipsize(android.text.TextUtils.TruncateAt.END);
            author.addView(who,new LinearLayout.LayoutParams(0,-2,1));
            TextView body=text(c,"",15,0xff191b25);
            body.setMaxLines(3);
            body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            body.setLineSpacing(dp(c,2),1);
            body.setPadding(dp(c,10),dp(c,9),dp(c,10),0);
            card.addView(body);
            TextView meta=text(c,"",11,0xff828390);
            meta.setSingleLine();
            meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
            meta.setPadding(dp(c,10),dp(c,5),dp(c,8),0);
            card.addView(meta);
            card.addView(author);
            LinearLayout bar=new LinearLayout(c);
            card.addView(bar);
            TextView counts=metric(bar),reply=metric(bar);
            return new Card(card,image,avatar,who,body,meta,counts,reply);
        }
        @Override public void onBindViewHolder(Card h,int at) {
            SocialStore.Post post=posts.get(at);h.counts.setEnabled(true);PhotoGrid.clear(h.image);
            PhotoGrid.clear(h.avatar);
            if(post.avatar()!=null)PhotoGrid.show(h.avatar,post.avatar());
            else {h.avatar.setImageResource(R.drawable.ic_profile);}
            h.image.setVisibility(post.photos().isEmpty()?View.GONE:View.VISIBLE);
            if(!post.photos().isEmpty()) {
                h.image.getLayoutParams().height=dp(h.itemView.getContext(),post.id()%3==0?156:post.id()%3==1?198:176);
                PhotoGrid.show(h.image,post.photos().get(0));
            }
            h.who.setText(post.name());h.body.setText(post.body());
            h.body.setVisibility(post.body().isBlank()?View.GONE:View.VISIBLE);
            h.meta.setText(formatPostTime(post.created()).substring(0,5)+" · "+(post.demo()?"演示 · ":"")+(post.place().isBlank()?"":post.place()+" · ")+SocialStore.visibilityLabel(post.visibility())
                    +(post.photos().size()>1?" · "+post.photos().size()+" 张":""));
            h.counts.setText((post.liked()?"♥  ":"♡  ")+post.likes());
            h.counts.setTextColor(post.liked()?0xffda4564:0xff313549);
            h.counts.setContentDescription((post.liked()?"取消喜欢":"喜欢")+"，"+post.likes());
            h.counts.setOnClickListener(v->{
                if(!v.isEnabled())return;
                v.setEnabled(false);
                ScreenTasks.run(CommunityFragment.this, () -> {
                    stores.social.like(post.id());
                    return stores.social.post(post.id());
                }, this::updatePost, error -> {
                    v.setEnabled(true);
                    status.setText(ScreenTasks.errorMessage(error));
                });
            });
            h.reply.setText("评论  "+post.comments());
            h.reply.setContentDescription("写评论，已有 "+post.comments()+" 条");
            h.reply.setOnClickListener(v->{
                var field=new android.widget.EditText(requireContext());field.setHint("回应 "+post.name()+"…");field.setMaxLines(5);
                var dialog=new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("写评论 · 本机").setView(field)
                        .setNegativeButton("取消",null).setPositiveButton("发送",null).create();
                dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(send->{
                    String body=field.getText().toString().trim();
                    if(body.isEmpty()){field.setError("写点内容再发送");return;}
                    send.setEnabled(false);
                    ScreenTasks.run(CommunityFragment.this, () -> {
                        stores.social.comment(post.id(), body);
                        return stores.social.post(post.id());
                    }, updated -> {
                        dialog.dismiss();
                        updatePost(updated);
                    }, error -> {
                        send.setEnabled(true);
                        field.setError(ScreenTasks.errorMessage(error));
                    });
                }));dialog.show();
            });
            h.itemView.setOnClickListener(v->startActivity(SocialPostActivity.open(requireContext(),post.id())));
        }
        private void updatePost(SocialStore.Post updated) {
            for (int i = 0; i < posts.size(); i++) {
                if (posts.get(i).id() == updated.id()) {
                    posts.set(i, updated);
                    notifyItemChanged(i);
                    return;
                }
            }
        }

        @Override public int getItemCount(){return posts.size();}
        @Override public void onViewRecycled(Card h){PhotoGrid.clear(h.image);PhotoGrid.clear(h.avatar);}
    }
    private static final class Card extends RecyclerView.ViewHolder {
        final ImageView image,avatar;final TextView who,body,meta,counts,reply;
        Card(View v,ImageView image,ImageView avatar,TextView who,TextView body,TextView meta,TextView counts,TextView reply){super(v);this.image=image;this.avatar=avatar;this.who=who;this.body=body;this.meta=meta;this.counts=counts;this.reply=reply;}
    }
}
