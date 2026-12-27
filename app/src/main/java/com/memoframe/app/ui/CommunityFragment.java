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

/** 根据账号和筛选条件切换本机与在线列表，协调搜索、发布和详情返回。 */
public final class CommunityFragment extends Fragment {
    private Stores stores;
    private String scope="all";
    private String keyword = "";
    private int generation;
    private boolean loading;
    private TextView status;
    private LocalFeedAdapter feed;
    private com.memoframe.app.social.CommunityClient client;
    private OnlineFeedAdapter online;
    private boolean remote;
    private String activeUser = "";
    private final androidx.activity.result.ActivityResultLauncher<Intent> result =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), response -> {
                if (response.getResultCode() != android.app.Activity.RESULT_OK || getView() == null) return;
                Intent data = response.getData();
                if (data == null || !client.signedIn() || !client.id().equals(activeUser)) return;
                if (data.hasExtra("published")) {
                    boolean wasMine = "mine".equals(scope);
                    scope = "mine";
                    keyword = "";
                    list().scrollToPosition(0);
                    ((RadioGroup)requireView().findViewById(R.id.community_tabs)).check(R.id.community_mine);
                    if (remote && wasMine) online.refresh(scope, keyword);
                } else if (data.hasExtra("post")) {
                    try {
                        online.update(new org.json.JSONObject(data.getStringExtra("post")), data.getBooleanExtra("deleted",false));
                    } catch (org.json.JSONException invalid) {
                        online.refresh(scope, keyword);
                    }
                } else if (data.hasExtra("friends_changed")) online.refresh(scope,keyword);
            });

    /** 把 fragment_community.xml 交给父类，系统创建 Fragment 的视图时就按这份布局加载。 */
    public CommunityFragment() { super(R.layout.fragment_community); }

    /** 构建当前数据对应的列表。 */
    private RecyclerView list() { return requireView().findViewById(R.id.community_feed); }

    /** 把目标模块作为 Intent 参数交给在线社群页，由返回结果决定是否刷新动态。 */
    void openOnline(String page) {
        result.launch(new Intent(requireContext(), OnlineCommunityActivity.class).putExtra(page,true));
    }

    /** 把帖子数据与评论模式传到详情页，返回时根据结果更新对应卡片。 */
    void openPost(org.json.JSONObject post, boolean comment) {
        result.launch(new Intent(requireContext(),OnlineCommunityActivity.class)
                .putExtra("post",post.toString()).putExtra("comment",comment));
    }

    /** 从会话和已存条件恢复动态来源，设置双栏布局，把筛选、搜索、发布和加载更多绑定到各自入口。 */
    @Override public void onViewCreated(View root,Bundle state) {
        stores = Stores.get(requireContext());
        client = new com.memoframe.app.social.CommunityClient(requireContext());
        scope = state == null ? requireActivity().getIntent().getStringExtra("community_scope") : state.getString("scope");
        if (scope == null) scope = "all";
        keyword = state == null ? "" : state.getString("keyword", "");
        activeUser = client.id();
        remote = client.signedIn() && (state != null ? state.getBoolean("remote") :
                (requireActivity().getIntent().getBooleanExtra("online_feed",false) || !requireActivity().getIntent().hasExtra("community_scope"))
                && (requireActivity().getIntent().getBooleanExtra("online_feed",false) || stores.preferences.getBoolean("show_online_feed",true)));
        status = root.findViewById(R.id.community_status);
        RecyclerView list = root.findViewById(R.id.community_feed);
        list.setLayoutManager(new androidx.recyclerview.widget.StaggeredGridLayoutManager(2, RecyclerView.VERTICAL));
        list.setItemAnimator(null);
        feed = new LocalFeedAdapter();
        TextView more = root.findViewById(R.id.community_more);
        online = new OnlineFeedAdapter(this,client,status,more);
        RadioGroup tabs = root.findViewById(R.id.community_tabs);
        tabs.setSaveEnabled(false);

        tabs.check("mine".equals(scope) ? R.id.community_mine : "friend".equals(scope) ? R.id.community_friend : R.id.community_all);
        tabs.setOnCheckedChangeListener((group,id) -> {
            scope = id == R.id.community_mine ? "mine" : id == R.id.community_friend ? "friend" : "all";
            applyQuery(keyword);
        });
        root.findViewById(R.id.community_compose).setOnClickListener(v -> {
            if (remote) openOnline("compose");
            else startActivity(new Intent(requireContext(),SocialComposeActivity.class));
        });
        root.findViewById(R.id.community_search).setOnClickListener(v -> search());
        root.findViewById(R.id.community_profile).setOnClickListener(v -> {
            if (remote) openOnline("account");
            else startActivity(new Intent(requireContext(),AccountActivity.class));
        });
        root.findViewById(R.id.community_source).setOnClickListener(v -> {
            if (!client.signedIn()) { openOnline("login"); return; }
            remote = !remote;
            stores.preferences.edit().putBoolean("show_online_feed",remote).apply();
            keyword = "";
            attachFeed();
            if(remote) refreshUnreadCount();
        });
        root.findViewById(R.id.community_friends).setOnClickListener(v -> openOnline("friends"));
        root.findViewById(R.id.community_notifications).setOnClickListener(v -> { lastInbox = 0; openOnline("inbox"); });
        root.findViewById(R.id.community_albums).setOnClickListener(v ->
                startActivity(new Intent(requireContext(),SharedAlbumActivity.class)));
        root.findViewById(R.id.community_options).setOnClickListener(this::showFeedOptions);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            /** 观察列表滚动位置，判断当前可见项目以及是否需要继续加载。 */
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if (dy > 0 && !view.canScrollVertically(1) && more.getVisibility() == View.VISIBLE) loadNextPage();
            }
        });
        more.setOnClickListener(v -> loadNextPage());
    }

    /** 把刷新放到更多菜单，只有在本机模式下才允许管理示例。 */
    private void showFeedOptions(View anchor) {
        var menu = new android.widget.PopupMenu(requireContext(), anchor);
        menu.getMenu().add("刷新动态").setOnMenuItemClickListener(item -> {

            applyQuery(keyword);
            lastInbox = 0;
            refreshUnreadCount();
            return true;
        });
        if (!remote) menu.getMenu().add("管理示例").setOnMenuItemClickListener(item -> {
            if (loading) return true;
            ChoiceSheet.show(requireContext(),"社群示例",new String[]{"添加／恢复示例","移除全部演示动态"},-1,at->setDemoPostsEnabled(at==0));
            return true;
        });
        menu.show();
    }

    /** 根据当前来源继续读取下一页动态，让触底与手动加载走相同路径。 */
    private void loadNextPage() {
        if (remote) online.loadMore();
        else if (!loading) load(false);
    }

    /** 根据本机与在线模式选择适配器，同时更新快捷入口、个人资料和发布按钮对应的目标。 */
    private void attachFeed() {
        View root = requireView();
        generation++;
        loading = false;
        status.setVisibility(View.VISIBLE);
        status.setOnClickListener(null);
        status.setClickable(false);
        boolean signed = client.signedIn();
        TextView title = root.findViewById(R.id.community_online);
        title.setText(remote ? "社群" : "本机日记");
        TextView profile = root.findViewById(R.id.community_profile);
        profile.setText(remote ? client.name()+"  ›" : "个人资料  ›");
        TextView source = root.findViewById(R.id.community_source);
        source.setText(!signed ? "在线登录" : remote ? "切到本机" : "切到在线");
        source.setContentDescription(!signed ? "登录在线社群" : remote ? "切换到本机日记" : "切换到在线社群");
        root.findViewById(R.id.community_links).setVisibility(signed && remote ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.community_compose).setContentDescription(remote ? "发布在线动态" : "写本机日记");
        root.findViewById(R.id.community_search).setContentDescription(remote ? "搜索在线动态" : "搜索本机日记");
        root.findViewById(R.id.community_more).setVisibility(View.GONE);
        if (!remote) online.detach();
        list().setAdapter(remote ? online : feed);
        applyQuery(keyword);
    }

    private long lastInbox;
    private boolean checkingInbox;
    /** 读取当前账号的通知并统计未读项，更新前核对会话，避免切换账号后显示旧数字。 */
    private void refreshUnreadCount() {
        if (!remote || !client.signedIn() || checkingInbox) return;
        long clock = android.os.SystemClock.elapsedRealtime();
        if (lastInbox != 0 && clock - lastInbox < 30000) return;
        checkingInbox = true;
        String session = client.id();
        TextView inbox = requireView().findViewById(R.id.community_notifications);
        ScreenTasks.run(this, () -> {
            var items = client.request("GET", "/notifications", null).getJSONArray("items");
            int unread = 0;
            for (int i=0; i<items.length(); i++) if (items.getJSONObject(i).optInt("read")==0) unread++;
            return unread;
        }, count -> {
            checkingInbox = false;
            if (session.equals(client.id())) lastInbox = android.os.SystemClock.elapsedRealtime();
            if (session.equals(client.id())) inbox.setText(count > 0 ? "通知 "+ Math.min(count,99) : "通知");
        }, error -> { checkingInbox=false; inbox.setText("通知"); });
    }

    /** 比较回到前台时的账号和上次显示账号，只有会话发生变化时才需要切换动态来源。 */
    @Override public void onResume() {
        super.onResume();
        if (!activeUser.equals(client.id())) {
            activeUser = client.id();
            remote = client.signedIn();
            keyword = "";
            lastInbox=0;
            online.close();
            online = new OnlineFeedAdapter(this,client,status,requireView().findViewById(R.id.community_more));
            list().setAdapter(null);
        }
        if (list().getAdapter() == null) attachFeed();
        else if (!remote) load(true,feed.posts.isEmpty() ? null : list().getLayoutManager().onSaveInstanceState());
        refreshUnreadCount();
    }

    /** 页面视图离开时解除列表绑定并停止旧的在线加载，避免重新进入后重复请求。 */
    @Override public void onDestroyView() {
        generation++;
        online.close();
        list().setAdapter(null);
        checkingInbox=false;
        lastInbox=0;
        super.onDestroyView();
    }

    /** 把 scope、keyword、remote 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("scope",scope);
        state.putString("keyword",keyword);
        state.putBoolean("remote",remote);
    }

    /** 显示当前的搜索词，输入确认后交给筛选入口，本机日记和在线社群分别使用自己的数据源。 */
    private void search() {
        var input = new android.widget.EditText(requireContext());
        input.setHint(remote ? "作者或动态文字" : "作者、文字或地点");
        input.setSingleLine();
        input.setText(keyword);
        input.setSelection(keyword.length());
        new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle(remote ? "搜索在线动态" : "搜索本机动态")
                .setView(input).setNegativeButton("取消", null)
                .setNeutralButton("清空", (dialog, which) -> applyQuery(""))
                .setPositiveButton("搜索", (dialog, which) -> applyQuery(input.getText().toString().trim())).show();
    }

    /** 将关键词送到当前数据源，刷新匹配帖子并显示退出搜索的入口。 */
    void applyQuery(String value) {
        keyword = value;
        list().scrollToPosition(0);
        if (remote) online.refresh(scope, keyword);
        else load(true);
    }

    /** 本机动态按筛选条件和最后一条编号分批读取，重置时替换旧数据，翻页时追加并检查是否还有下一批。 */
    private void load(boolean reset) {
        load(reset, null);
    }

    /** 本机动态按筛选条件和最后一条编号分批读取，重置时替换旧数据，翻页时追加并检查是否还有下一批。 */
    private void load(boolean reset, android.os.Parcelable position) {
        View root=getView();if(root==null)return;
        int token=++generation;String chosen=scope;loading=true;
        String query = keyword;
        int loaded = feed.posts.size();
        long before=reset||feed.posts.isEmpty()?0:feed.posts.get(feed.posts.size()-1).id();
        if(reset && position == null){status.setVisibility(View.VISIBLE);feed.posts.clear();feed.notifyDataSetChanged();status.setText("正在读取动态…");root.findViewById(R.id.community_more).setVisibility(View.GONE);}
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
            if (reset) feed.notifyDataSetChanged();
            else feed.notifyItemRangeInserted(loaded,posts.size());
            if (position != null) {
                RecyclerView list = root.findViewById(R.id.community_feed);
                list.getLayoutManager().onRestoreInstanceState(position);
            }
            root.findViewById(R.id.community_more).setVisibility(!posts.isEmpty() && posts.size() % 30 == 0 ? View.VISIBLE : View.GONE);
            status.setOnClickListener(query.isEmpty() ? null : v -> applyQuery(""));
            status.setClickable(!query.isBlank());
            status.setText(!query.isBlank() ? (feed.posts.isEmpty() ? "未找到" : "搜索") + "「"
                    + android.text.TextUtils.ellipsize(query, status.getPaint(), dp(requireContext(), 150),
                            android.text.TextUtils.TruncateAt.END) + "」  ·  清除 ×" : feed.posts.isEmpty() ? switch (chosen) {
                case "friend" -> "本机暂无好友动态，可在在线社群查看好友分享。";
                case "mine" -> "写下日常，挑几张照片，留下第一条动态。";
                default -> "这里还很安静，点右上角 ＋ 写一条动态。";
            } : "");
            status.setVisibility(status.length()==0 ? View.GONE : View.VISIBLE);
        }, error -> {
            if (token == generation) loadFailed(error);
        });
    }

    /** 显示本次查询失败的原因，并将重试入口恢复为可操作状态。 */
    private void loadFailed(Exception error) {
        loading = false;
        status.setVisibility(View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        status.setText(ScreenTasks.errorMessage(error));
    }

    /** 在后台添加或移除本机示例，完成后重新查询当前筛选结果。 */
    private void setDemoPostsEnabled(boolean add) {
        loading = true;
        int ticket=++generation;
        status.setVisibility(View.VISIBLE);
        status.setText(add ? "正在准备社群示例…" : "正在移除演示动态…");
        ScreenTasks.run(this, () -> {
            if (add) stores.socialExamples.add();
            else stores.socialExamples.remove();
            return null;
        }, ignored -> { if(ticket==generation) load(true); }, e -> { if(ticket==generation) loadFailed(e); });
    }

    private final class LocalFeedAdapter extends RecyclerView.Adapter<Card> {
        final List<SocialStore.Post> posts=new ArrayList<>();
        /** 为根据账号和筛选条件切换本机与在线列表创建列表行，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public Card onCreateViewHolder(ViewGroup parent,int type) {
            var c=parent.getContext();LinearLayout card=column(c);
            card.setBackground(roundedBackground(c,0xffffffff,15));
            card.setClipToOutline(true);
            var params=new RecyclerView.LayoutParams(-1,-2);params.setMargins(dp(c,4),dp(c,4),dp(c,4),dp(c,6));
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
            TextView counts=PhotoViews.addPostAction(bar),reply=PhotoViews.addPostAction(bar);
            return new Card(card,image,avatar,who,body,meta,counts,reply);
        }
        /** 取当前位置的动态重新填充复用的卡片，为本次内容绑定点击回调。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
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
            h.meta.setText(formatPostTime(post.created()).substring(0,5)+" · "+(post.place().isBlank()?"":post.place()+" · ")+SocialStore.visibilityLabel(post.visibility())
                    +(post.photos().size()>1?" · "+post.photos().size()+" 张":""));
            PhotoViews.bindPostAction(h.counts, String.valueOf(post.likes()),
                    post.liked()?R.drawable.ic_hearted:R.drawable.ic_heart,post.liked()?0xffda4564:0xff53596b);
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
                    status.setVisibility(View.VISIBLE);
        status.setText(ScreenTasks.errorMessage(error));
                });
            });
            PhotoViews.bindPostAction(h.reply, String.valueOf(post.comments()),
                    R.drawable.ic_feed_comment,0xff53596b);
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
        /** 用返回的帖子状态局部更新对应卡片。 */
        private void updatePost(SocialStore.Post updated) {
            for (int i = 0; i < posts.size(); i++) {
                if (posts.get(i).id() == updated.id()) {
                    posts.set(i, updated);
                    notifyItemChanged(i);
                    return;
                }
            }
        }

        /** 以 posts 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
        @Override public int getItemCount(){return posts.size();}
        /** 回收动态卡片前同时解除头像和正文图片加载，防止二者在下一条动态里串图。 */
        @Override public void onViewRecycled(Card h){PhotoGrid.clear(h.image);PhotoGrid.clear(h.avatar);}
    }
    private static final class Card extends RecyclerView.ViewHolder {
        final ImageView image,avatar;final TextView who,body,meta,counts,reply;
        /** 保存列表行的控件和操作入口，数据变化时复用这行的视图。 */
        Card(View v,ImageView image,ImageView avatar,TextView who,TextView body,TextView meta,TextView counts,TextView reply){super(v);this.image=image;this.avatar=avatar;this.who=who;this.body=body;this.meta=meta;this.counts=counts;this.reply=reply;}
    }
}
