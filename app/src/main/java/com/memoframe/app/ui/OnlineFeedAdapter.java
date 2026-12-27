package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.social.CommunityClient;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.memoframe.app.ui.PhotoViews.*;

/** 分页加载在线动态，绑定可见卡片并处理局部互动与封面复用。
 * Only bind visible cards. Keep the cover queue independent from login and interaction requests. */
final class OnlineFeedAdapter extends RecyclerView.Adapter<OnlineFeedAdapter.Card> {
    private final CommunityFragment host;
    private final CommunityClient client;
    private final ArrayList<JSONObject> posts = new ArrayList<>();
    private final HashSet<Long> pendingLikes = new HashSet<>();
    private final java.util.concurrent.ExecutorService covers = Executors.newFixedThreadPool(3);
    private final LruCache<Long, Bitmap> cache = new LruCache<>(8*1024*1024) {
        /** 向缓存报告该条目的实际占用量。 */
        @Override protected int sizeOf(Long id, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private volatile int version;
    private long before;
    private boolean busy;
    private boolean more;
    private String scope, keyword;
    private final TextView message, next;

    /** 初始化 OnlineFeedAdapter，将宿主、社群客户端、message、next保存在实例中。 */
    OnlineFeedAdapter(CommunityFragment host, CommunityClient client, TextView message, TextView next) {
        this.host = host;
        this.client = client;
        this.message = message;
        this.next = next;
        setHasStableIds(true);
    }

    /** 释放本次使用的资源。 */
    void close() {
        detach();
        covers.shutdownNow();
    }

    /** 断开列表和当前请求的关联，旧的分页响应不能填进下一次打开的列表。 */
    void detach() {
        version++;
        busy=false;
        pendingLikes.clear();
        cache.evictAll();
    }

    /** 保存当前查询范围并重置分页位置，清掉上一轮不应该再显示的卡片，再取第一页。 */
    void refresh(String filter, String query) {
        scope = filter;
        keyword = query.trim().toLowerCase(Locale.ROOT);
        version++;
        before = 0;
        more = true;
        busy = false;
        posts.clear();
        notifyDataSetChanged();
        next.setVisibility(View.GONE);
        message.setOnClickListener(keyword.isEmpty() ? null : v -> host.applyQuery(""));
        loadMore();
    }

    /** 记录本次请求对应的筛选批次和游标。请求返回时只把当前批次的记录追加到列表。 */
    void loadMore() {
        if (busy || !more) return;
        busy = true;
        int token = version;
        String path = "/posts?scope=" + scope + (before > 0 ? "&before=" + before : "");
        next.setVisibility(View.GONE);
        show(posts.isEmpty() ? "正在读取动态…" : "正在读取更多…");
        ScreenTasks.run(host, () -> client.request("GET", path, null).getJSONArray("items"), items -> {
            if (token != version) return;
            busy = false;
            int start = posts.size();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                before = item.optLong("id");
                String searchable = item.optString("body") + " " + item.optString("name");
                if (keyword.isEmpty() || searchable.toLowerCase(Locale.ROOT).contains(keyword)) posts.add(item);
            }
            if (posts.size() > start) notifyItemRangeInserted(start, posts.size() - start);
            more = items.length() == 30 && before > 0;
            next.setText(keyword.isEmpty() ? "加载更多" : "继续搜索更早的动态");
            next.setVisibility(more ? View.VISIBLE : View.GONE);
            if (!keyword.isEmpty()) show("「" + keyword + "」 · " + posts.size() + " 条   清除 ×");
            else if (posts.isEmpty()) show(switch (scope) {
                case "friend" -> "好友还没有分享，点「好友与申请」添加朋友";
                case "mine" -> "点右上角 ＋ 发布第一条动态";
                default -> "还没有动态，点右上角 ＋ 分享照片";
            });
            else show("");
        }, error -> {
            if (token != version) return;
            busy = false;
            show(error instanceof IllegalArgumentException ? error.getMessage() : "连接失败，点这里重试");
            message.setOnClickListener(v -> {
                if (client.signedIn()) loadMore();
                else host.openOnline("login");
            });
        });
    }

    /** 把空列表或请求状态提示放到动态区，让用户知道是否仍有内容可以读取。 */
    private void show(String text) {
        message.setText(text);
        message.setClickable(!text.isEmpty() && message.hasOnClickListeners());
        message.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** 以 posts 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
    @Override public int getItemCount() { return posts.size(); }
    /** 按记录自身的 ID 标识卡片，插入或排序后原来那条内容仍可被识别。 */
    @Override public long getItemId(int position) { return posts.get(position).optLong("id"); }

    /**
     * 根据动态 ID 找到现有卡片，按详情页返回的删除标记移除或重新绑定。
     * 按项目标识找到需要重绑的单项，保留其他卡片的滚动与加载状态。
     */
    void update(JSONObject changed, boolean deleted) {
        for (int i = 0; i < posts.size(); i++) {
            if (getItemId(i) != changed.optLong("id")) continue;
            if (deleted) {
                posts.remove(i);
                cache.remove(changed.optLong("id"));
                notifyItemRemoved(i);
                if (posts.isEmpty()) refresh(scope, keyword);
            } else {
                posts.set(i, changed);
                notifyItemChanged(i, "metrics");
            }
            return;
        }
    }

    static final class Card extends RecyclerView.ViewHolder {
        final ImageView cover;
        final TextView badge, author, body, time, like, reply;
        Future<?> task;

        /** 缓存 Card 这一行需要访问的子控件，后面绑定照片或数据时直接取用。 */
        Card(Context c) {
            super(column(c));
            LinearLayout card = (LinearLayout) itemView;
            card.setBackground(roundedBackground(c, Color.WHITE, 16));
            card.setClipToOutline(true);
            var params = new RecyclerView.LayoutParams(-1,-2);
            params.setMargins(dp(c,4),dp(c,4),dp(c,4),dp(c,7));
            card.setLayoutParams(params);
            var frame = new FrameLayout(c);
            card.addView(frame);
            cover = new ImageView(c);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundColor(0xffe9edf5);
            frame.addView(cover, new FrameLayout.LayoutParams(-1,dp(c,180)));
            badge = text(c,"",11,Color.WHITE);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(roundedBackground(c,0x990e1220,10));
            badge.setPadding(dp(c,7),dp(c,3),dp(c,7),dp(c,3));
            var overlay = new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END);
            overlay.setMargins(0,dp(c,8),dp(c,8),0);
            frame.addView(badge,overlay);
            body = text(c,"",15,0xff191b26);
            body.setMaxLines(4);
            body.setEllipsize(TextUtils.TruncateAt.END);
            body.setLineSpacing(dp(c,2),1);
            body.setPadding(dp(c,11),dp(c,10),dp(c,11),0);
            card.addView(body);
            var info = new LinearLayout(c);
            info.setPadding(dp(c,11),dp(c,9),dp(c,10),0);
            info.setGravity(Gravity.CENTER_VERTICAL);
            card.addView(info);
            author = text(c,"",12,0xff454a62);
            author.setSingleLine();
            author.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(author,new LinearLayout.LayoutParams(0,-2,1));
            time = text(c,"",11,0xff85899b);
            info.addView(time);
            var actions = new LinearLayout(c);
            card.addView(actions);
            like = PhotoViews.addPostAction(actions);
            reply = PhotoViews.addPostAction(actions);
        }
    }

    // Center the icon and the number as a pair, with a generous target for each action.
    /** 为分页加载在线动态创建列表行，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
    @Override public Card onCreateViewHolder(ViewGroup parent, int type) {
        return new Card(parent.getContext());
    }

    /** 识别局部更新的标记。能只重绑操作区时就复用原照片，其他情况走完整绑定。 */
    @Override public void onBindViewHolder(Card h, int i, java.util.List<Object> payloads) {
        if (payloads.isEmpty()) onBindViewHolder(h,i);
        else bindActions(h,posts.get(i));
    }

    /** 绑定这一行之前先清掉上一项残留的画面，新的缩略图异步就绪时再填充。 */
    @Override public void onBindViewHolder(Card h,int i) {
        JSONObject post = posts.get(i);
        int count = post.optInt("photo_count");
        h.body.setText(post.optString("body"));
        h.body.setVisibility(h.body.getText().length() == 0 ? View.GONE : View.VISIBLE);
        h.author.setText(post.optString("name"));
        h.time.setText(formatPostTime(post.optLong("created")).substring(0,5));
        h.badge.setVisibility(count > 1 ? View.VISIBLE : View.GONE);
        h.badge.setText(count + " 张");
        h.itemView.setOnClickListener(v -> { if (!pendingLikes.contains(post.optLong("id"))) host.openPost(post,false); });
        h.cover.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        h.cover.getLayoutParams().height = dp(h.itemView.getContext(), i % 3 == 1 ? 161 : 203);
        if (h.task != null) h.task.cancel(false);
        h.cover.setOnClickListener(null);
        h.cover.setClickable(false);
        h.cover.setContentDescription("查看动态照片");
        h.cover.setImageDrawable(null);
        if (count > 0) cover(h,post.optLong("id"));
        bindActions(h,post);
    }

    /** 读取当前帖子的互动数与点赞状态，并给卡片绑定点赞和评论入口。先将输入写入 JSON 对象，再以 POST 提交给社区服务。 */
    private void bindActions(Card h,JSONObject post) {
        long id = post.optLong("id");
        boolean liked = post.optBoolean("liked");
        PhotoViews.bindPostAction(h.like, String.valueOf(post.optInt("likes")),
                liked ? R.drawable.ic_hearted : R.drawable.ic_heart,liked ? 0xffe54c6f : 0xff53596b);
        h.like.setContentDescription((liked ? "取消喜欢" : "喜欢") + "，" + post.optInt("likes"));
        h.like.setEnabled(!pendingLikes.contains(id));
        h.like.setOnClickListener(v -> {
            if (!pendingLikes.add(id)) return;
            int token = version;
            v.setEnabled(false);
            setLiked(post,!liked);
            bindActions(h,post);
            ScreenTasks.run(host, () -> client.request("POST","/posts/"+id+"/like",new JSONObject().put("liked",!liked)), ok -> {
                pendingLikes.remove(id);
                if (token == version) update(post,false);
                else refreshLike(id,!liked);
            }, error -> {
                pendingLikes.remove(id);
                if (token == version) {
                    setLiked(post,liked);
                    update(post,false);
                } else refreshLike(id,liked);
                Toast.makeText(host.requireContext(),"点赞失败，请重试",Toast.LENGTH_SHORT).show();
            });
        });
        PhotoViews.bindPostAction(h.reply, String.valueOf(post.optInt("comments")),
                R.drawable.ic_feed_comment,0xff53596b);
        h.reply.setContentDescription("评论，已有 "+post.optInt("comments")+" 条");
        h.reply.setOnClickListener(v -> host.openPost(post,true));
    }

    /** 对照帖子标识刷新点赞区域，防止请求回来时误改复用后的其他卡片。 */
    private void refreshLike(long id, boolean liked) {
        for (JSONObject item : posts) {
            if (item.optLong("id") == id) {
                setLiked(item,liked);
                update(item,false);
                break;
            }
        }
    }

    /** 在内存中的动态对象上同时修改点赞状态和计数，给局部重绘提供一致的数据。 */
    static void setLiked(JSONObject post,boolean liked) {
        if (post.optBoolean("liked") == liked) return;
        try {
            post.put("liked",liked);
            post.put("likes",Math.max(0,post.optInt("likes")+(liked?1:-1)));
        } catch (org.json.JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** 只为可见卡片取封面，异步返回时检查卡片仍然对应同一帖子。第一次仅读尺寸，第二次按算好的采样率分配像素内存。 */
    private void cover(Card card,long id) {
        Bitmap cached = cache.get(id);
        if (cached != null) {
            card.cover.setImageBitmap(cached);
            return;
        }
        int token = version;
        card.task = covers.submit(() -> {
            if (token != version || !client.signedIn()) return;
            try {
                byte[] raw = client.photo(id,0);
                var options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(raw,0,raw.length,options);
                options.inJustDecodeBounds = false;
                options.inSampleSize = 1;
                int edge = Math.max(options.outWidth,options.outHeight);
                while (edge/options.inSampleSize > 780) options.inSampleSize *= 2;
                Bitmap bitmap = BitmapFactory.decodeByteArray(raw,0,raw.length,options);
                if (bitmap == null) throw new java.io.IOException();
                card.itemView.post(() -> {
                    if (token != version || covers.isShutdown()) return;
                    cache.put(id,bitmap);
                    if (card.getItemId() == id) card.cover.setImageBitmap(bitmap);
                });
            } catch (Exception error) {
                card.itemView.post(() -> {
                    if (token != version || card.getItemId() != id) return;
                    card.cover.setImageResource(android.R.drawable.stat_notify_sync_noanim);
                    card.cover.setContentDescription("点按重新加载图片");
                    card.cover.setOnClickListener(v -> {
                        card.cover.setOnClickListener(null);
                        card.cover.setClickable(false);
                        card.cover.setImageDrawable(null);
                        cover(card,id);
                    });
                });
            }
        });
    }

    /** 取消该行尚未完成的图片任务，清掉上次绑定的结果和按钮状态。 */
    @Override public void onViewRecycled(Card card) {
        if (card.task != null) card.task.cancel(false);
        card.cover.setImageDrawable(null);
        card.cover.setOnClickListener(null);
        card.cover.setClickable(false);
    }
}

