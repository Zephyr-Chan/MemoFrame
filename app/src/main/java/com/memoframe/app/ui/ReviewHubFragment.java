package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import androidx.fragment.app.Fragment;
import com.memoframe.app.R;

/** The home offers organizing entries; video playback occupies this same destination. */
public final class ReviewHubFragment extends Fragment {
    public ReviewHubFragment(){super(R.layout.fragment_review_hub);}
    @Override public void onViewCreated(View root,Bundle state){
        if(getChildFragmentManager().findFragmentById(R.id.review_content)==null)show(false);
    }
    public void show(boolean video){
        if (!isAdded() || getChildFragmentManager().isStateSaved()) return;
        getChildFragmentManager().beginTransaction().replace(R.id.review_content,
                video?new VideoFragment():new DiscoverFragment()).commit();
    }
}
