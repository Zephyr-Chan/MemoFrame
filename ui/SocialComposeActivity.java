package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;

public final class SocialComposeActivity extends ToolActivity {
    private final List<Photo> selected=new ArrayList<>();
    private EditText body,place;
    private TextView visibility,choose;
    private PhotoGrid preview;
    private View grid;
    private String audience="PUBLIC";
    private String draftKey;
    private boolean saving,saved,restoring=true;
    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);title("写一条动态");status.setText("照片与文字 · 保存到本机社群");
        var form=getLayoutInflater().inflate(R.layout.view_social_compose,null);
        ScrollView scroll=new ScrollView(this);scroll.addView(form);content(scroll);
        body=form.findViewById(R.id.social_body);place=form.findViewById(R.id.social_place);
        visibility=form.findViewById(R.id.social_visibility);choose=form.findViewById(R.id.social_pick);
        grid=form.findViewById(R.id.social_preview);
        preview=new PhotoGrid((androidx.recyclerview.widget.RecyclerView)grid,3,photo->
                new AlertDialog.Builder(this).setTitle("移除这张照片？").setNegativeButton("保留",null)
                        .setPositiveButton("移除",(d,w)->{selected.removeIf(p->p.id()==photo.id());render();}).show(),photo->"");
        var prefs=stores.preferences;
        draftKey=prefs.getString("social_draft_key",null);
        if(draftKey==null){draftKey=java.util.UUID.randomUUID().toString();prefs.edit().putString("social_draft_key",draftKey).apply();}
        choose.setEnabled(false);
        body.setText(prefs.getString("social_draft_body",""));place.setText(prefs.getString("social_draft_place",""));
        audience=prefs.getString("social_draft_visibility","PUBLIC");
        if(!List.of("PUBLIC","FRIENDS","PRIVATE").contains(audience))audience="PUBLIC";
        String ids=prefs.getString("social_draft_photos","[]");
        run(()->{
            List<Photo> restored=new ArrayList<>();var data=new org.json.JSONArray(ids);
            for(int i=0;i<Math.min(9,data.length());i++) {Photo photo=stores.media.photo(data.getLong(i));if(photo!=null&&photo.available())restored.add(photo);}
            return restored;
        },photos->{selected.addAll(photos);restoring=false;choose.setEnabled(true);render();},error->{
            restoring=false;choose.setEnabled(true);status.setText(errorMessage(error));
        });
        choose.setOnClickListener(v->{if(saving)return;run(()->stores.memories.selectable(),photos->
                EventDialogs.photos(this,"为动态挑选照片",photos,1,9,chosen->{selected.clear();selected.addAll(chosen);render();}));});
        visibility.setOnClickListener(v->{if(saving)return;ChoiceSheet.show(this,"谁可以看到",new String[]{"公开","好友可见","仅自己"},
                List.of("PUBLIC","FRIENDS","PRIVATE").indexOf(audience),at->{audience=List.of("PUBLIC","FRIENDS","PRIVATE").get(at);render();});});
        action("保存动态",this::save);
        action("放弃草稿",()->{if(saving)return;new AlertDialog.Builder(this).setTitle("放弃这条草稿？")
                .setNegativeButton("继续写",null).setPositiveButton("放弃",(d,w)->{clearDraft();saved=true;finish();}).show();});
        render();
    }
    private void render() {
        preview.replace(List.copyOf(selected));grid.setVisibility(selected.isEmpty()?View.GONE:View.VISIBLE);
        choose.setText("＋ 选择照片 · 已选 "+selected.size()+" / 9");
        visibility.setText("可见范围："+com.memoframe.app.social.SocialStore.visibilityLabel(audience));
    }
    private void save() {
        if(saving||restoring)return;
        String text=body.getText().toString(),location=place.getText().toString(),range=audience;
        List<Photo> photos=List.copyOf(selected);
        try {com.memoframe.app.social.SocialStore.validatePost(text,location,range,photos.size());}
        catch(IllegalArgumentException e){status.setText(e.getMessage());return;}
        saving=true;enableActions(false);choose.setEnabled(false);visibility.setEnabled(false);
        body.setEnabled(false);place.setEnabled(false);
        status.setText("正在保存照片与动态…");
        run(()->stores.social.publish(text,location,range,photos,draftKey),id->{
            saved=true;clearDraft();startActivity(SocialPostActivity.open(this,id));finish();
        },error->{saving=false;enableActions(true);choose.setEnabled(true);visibility.setEnabled(true);body.setEnabled(true);place.setEnabled(true);status.setText(errorMessage(error));});
    }
    @Override protected void onPause() {
        super.onPause();if(saved||body==null)return;
        var ids=new org.json.JSONArray();for(Photo photo:selected)ids.put(photo.id());
        stores.preferences.edit().putString("social_draft_body",body.getText().toString()).putString("social_draft_place",place.getText().toString())
                .putString("social_draft_visibility",audience).putString("social_draft_photos",ids.toString()).apply();
    }
    private void clearDraft(){stores.preferences.edit().remove("social_draft_body").remove("social_draft_place")
            .remove("social_draft_visibility").remove("social_draft_photos").remove("social_draft_key").apply();}
}
