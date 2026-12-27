package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import androidx.fragment.app.Fragment;
import com.memoframe.app.R;

/** 在回顾标签中按用户选择切换照片和视频等子页面。
 * The home offers organizing entries; video playback occupies this same destination. */
public final class ReviewHubFragment extends Fragment {
    /** 把 fragment_review_hub.xml 交给父类，系统创建 Fragment 的视图时就按这份布局加载。 */
    public ReviewHubFragment(){super(R.layout.fragment_review_hub);}
    /** 将已经创建的根布局交给 show，由它装配当前内容。 */
    @Override public void onViewCreated(View root,Bundle state){
        if(getChildFragmentManager().findFragmentById(R.id.review_content)==null)show(false);
    }
    /** 如果 Fragment 状态已经保存，先暂存目标页面和下标，等恢复后再替换内容，避免丢失这次跳转。 */
    public void show(boolean video){
        if (!isAdded() || getChildFragmentManager().isStateSaved()) return;
        getChildFragmentManager().beginTransaction().replace(R.id.review_content,
                video?new VideoFragment():new DiscoverFragment()).commit();
    }
}
