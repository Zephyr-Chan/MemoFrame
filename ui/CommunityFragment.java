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
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import com.bumptech.glide.Glide;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.social.SocialStore;
import java.util.ArrayList;
import java.util.List;
import static com.memoframe.app.ui.SocialUi.*;

public final class CommunityFragment extends Fragment {
    private Stores stores;
    private String scope="all";
    private int generation;
    private boolean loading;
    private TextView status;
    private Feed feed;
    public CommunityFragment() {super(R.layout.fragment_community);}
    @Override public void onViewCreated(View root,Bundle state) {
        stores=Stores.get(requireContext());
        scope=state==null?requireActivity().getIntent().getStringExtra("community_scope"):state.getString("scope","all");
        if(scope==null)scope="all";
        status=root.findViewById(R.id.community_status);
        RecyclerView list=root.findViewById(R.id.community_feed);
        list.setLayoutManager(new StaggeredGridLayoutManager(2,StaggeredGridLayoutManager.VERTICAL));
        list.setItemAnimator(null);feed=new Feed();list.setAdapter(feed);
        RadioGroup tabs=root.findViewById(R.id.community_tabs);
        tabs.check("mine".equals(scope)?R.id.community_mine:"friend".equals(scope)?R.id.community_friend:R.id.community_all);
        tabs.setOnCheckedChangeListener((group,id)->{
            scope=id==R.id.community_mine?"mine":id==R.id.community_friend?"friend":"all";load(true);
        });
        root.findViewById(R.id.community_compose).setOnClickListener(v->startActivity(new Intent(requireContext(),SocialComposeActivity.class)));
        root.findViewById(R.id.community_profile).setOnClickListener(v->startActivity(new Intent(requireContext(),AccountActivity.class)));
        root.findViewById(R.id.community_more).setOnClickListener(v->{if(!loading)load(false);});
        root.findViewById(R.id.community_examples).setOnClickListener(v->{
            if(loading)return;
            ChoiceSheet.show(requireContext(),"社群示例",new String[]{"添加／恢复示例","移除全部演示动态"},-1,at->examples(at==0));
        });
    }
    @Override public void onResume() {super.onResume();load(true);}
    @Override public void onSaveInstanceState(Bundle state) {super.onSaveInstanceState(state);state.putString("scope",scope);}
    private void load(boolean reset) {
        View root=getView();if(root==null)return;
        int token=++generation;String chosen=scope;loading=true;
        long before=reset||feed.posts.isEmpty()?0:feed.posts.get(feed.posts.size()-1).id();
        if(reset){feed.posts.clear();feed.notifyDataSetChanged();status.setText("正在读取动态…");root.findViewById(R.id.community_more).setVisibility(View.GONE);}
        stores.io.execute(()->{
            try {
                if(!stores.preferences.getBoolean("social_examples_initialized",false))stores.socialExamples.add();
                var posts=stores.social.feed(chosen,before);
                root.post(()->{
                    if(getView()!=root||token!=generation)return;loading=false;
                    if(reset)feed.posts.clear();feed.posts.addAll(posts);feed.notifyDataSetChanged();
                    root.findViewById(R.id.community_more).setVisibility(posts.size()==30?View.VISIBLE:View.GONE);
                    status.setText(feed.posts.isEmpty()?("friend".equals(chosen)?"还没有好友动态。在线账户与好友连接将在后续接入。"
                            :"mine".equals(chosen)?"写下日常，挑几张照片，留下第一条动态。":"这里还很安静，点右上角 ＋ 写一条动态。")
                            :posts.stream().anyMatch(SocialStore.Post::demo)?"含演示动态与虚构人物 · 可在上方移除示例"
                            :"mine".equals(chosen)?"自己的记录 · 包含仅自己可见的动态":"照片与文字，都留在这台设备上");
                });
            } catch(Exception error) {root.post(()->{if(getView()==root&&token==generation){loading=false;status.setText(ToolActivity.errorMessage(error));}});}
        });
    }
    private void examples(boolean add){
        View root=getView();if(root==null)return;loading=true;++generation;
        status.setText(add?"正在准备社群示例…":"正在移除演示动态…");
        stores.io.execute(()->{
            try{if(add)stores.socialExamples.add();else stores.socialExamples.remove();root.post(()->{if(getView()==root)load(true);});}
            catch(Exception error){root.post(()->{if(getView()==root){loading=false;status.setText(ToolActivity.errorMessage(error));}});}
        });
    }
    private final class Feed extends RecyclerView.Adapter<Card> {
        final List<SocialStore.Post> posts=new ArrayList<>();
        @Override public Card onCreateViewHolder(ViewGroup parent,int type) {
            var c=parent.getContext();LinearLayout card=column(c);
            card.setPadding(dp(c,8),dp(c,8),dp(c,8),dp(c,12));card.setBackground(paper(c,0xffffffff,12));
            var params=new StaggeredGridLayoutManager.LayoutParams(-1,-2);params.setMargins(dp(c,4),dp(c,4),dp(c,4),dp(c,12));
            card.setLayoutParams(params);
            ImageView image=new ImageView(c);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(paper(c,0xffeeeef2,6));image.setClipToOutline(true);card.addView(image,new LinearLayout.LayoutParams(-1,dp(c,178)));
            LinearLayout author=new LinearLayout(c);author.setGravity(android.view.Gravity.CENTER_VERTICAL);
            author.setPadding(0,dp(c,10),0,dp(c,7));
            ImageView avatar=new ImageView(c);avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setBackground(paper(c,0xffeeebf3,12));avatar.setClipToOutline(true);
            author.addView(avatar,new LinearLayout.LayoutParams(dp(c,24),dp(c,24)));
            TextView who=text(c,"",10,0xff7c818b);who.setPadding(dp(c,6),0,0,0);who.setMaxLines(2);
            author.addView(who,new LinearLayout.LayoutParams(0,-2,1));card.addView(author);
            TextView body=text(c,"",15,0xff272b34);body.setMaxLines(5);body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            body.setLineSpacing(dp(c,3),1);card.addView(body);
            TextView meta=text(c,"",10,0xff9a9ea7);meta.setPadding(0,dp(c,9),0,dp(c,6));card.addView(meta);
            TextView counts=text(c,"",12,0xff69717d);counts.setMinHeight(dp(c,32));card.addView(counts);
            return new Card(card,image,avatar,who,body,meta,counts);
        }
        @Override public void onBindViewHolder(Card h,int at) {
            SocialStore.Post post=posts.get(at);Glide.with(h.image).clear(h.image);
            Glide.with(h.avatar).clear(h.avatar);
            if(post.avatar()!=null)PhotoGrid.show(h.avatar,post.avatar());
            else {h.avatar.setImageResource(R.drawable.ic_profile);}
            h.image.setVisibility(post.photos().isEmpty()?View.GONE:View.VISIBLE);
            if(!post.photos().isEmpty()) {
                h.image.getLayoutParams().height=dp(h.itemView.getContext(),at%3==0?218:170);
                PhotoGrid.show(h.image,post.photos().get(0));
            }
            h.who.setText(post.name()+"\n"+time(post.created()));h.body.setText(post.body());
            h.body.setVisibility(post.body().isBlank()?View.GONE:View.VISIBLE);
            h.meta.setText((post.demo()?"演示 · ":"")+(post.place().isBlank()?"":post.place()+" · ")+SocialStore.visibilityLabel(post.visibility())
                    +(post.photos().size()>1?" · "+post.photos().size()+" 张":""));
            h.counts.setText((post.liked()?"♥ ":"♡ ")+post.likes()+"      评论 "+post.comments());
            h.itemView.setOnClickListener(v->startActivity(SocialPostActivity.open(requireContext(),post.id())));
        }
        @Override public int getItemCount(){return posts.size();}
        @Override public void onViewRecycled(Card h){Glide.with(h.image).clear(h.image);Glide.with(h.avatar).clear(h.avatar);}
    }
    private static final class Card extends RecyclerView.ViewHolder {
        final ImageView image,avatar;final TextView who,body,meta,counts;
        Card(View v,ImageView image,ImageView avatar,TextView who,TextView body,TextView meta,TextView counts){super(v);this.image=image;this.avatar=avatar;this.who=who;this.body=body;this.meta=meta;this.counts=counts;}
    }
}
