package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import com.memoframe.app.media.MediaOutput;

import android.graphics.*;
import android.os.Bundle;
import android.widget.*;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import java.util.*;
import static com.memoframe.app.ui.PhotoViews.*;

/** 选择版式和照片，编辑画报并刷新预览。 */
public final class EditorialActivity extends ToolActivity {
    private List<Photo> library;
    private final ArrayList<Photo> selection=new ArrayList<>();
    private String headline,subtitle;
    private int layout, revision, palette, font, focus;
    private final List<TextView> adjustments = new ArrayList<>();
    private static final String[] paletteNames = {"原色", "海盐", "陶土", "松林", "墨黑"};
    private static final String[] fontNames = {"宋体", "黑体", "斜体", "等宽"};
    private static final String[] focusNames = {"居中", "靠上", "靠下", "靠左", "靠右"};
    private static final int[] papers = {0, 0xffe5f0f3, 0xfff5e3d2, 0xff173831, 0xff161617};
    private static final int[] inks = {0, 0xff103449, 0xff783d2e, 0xfff3f4d4, 0xfff7f4ed};
    private boolean saving;
    private ImageView preview;
    private LinearLayout strip;
    private TextView export;
    private final ArrayList<TextView> tabs=new ArrayList<>();
    private static final String[] themes = {"山脊", "白昼", "夜航", "画报"};
    /** 从 Intent 读出入口参数，初始化画报模板和纸面预览。关联操作可从 choose、build 的调用处定位。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);title("影像排版");status.setText("读取精选照片…");
        headline=getIntent().getStringExtra("title");subtitle=getIntent().getStringExtra("note");
        if(headline==null)headline="沿途的光";
        if(subtitle==null)subtitle="";
        action("重新选择照片",()->{if(library!=null&&!library.isEmpty())choose();});
        run(()->{
            stores.index.photos(new android.os.CancellationSignal());
            return stores.memories.selectable();
        },all->{
            library=all;
            if(all.isEmpty()){status.setText("请先导入照片，或在图库加载样片");return;}
            long[] ids=getIntent().getLongArrayExtra("selection");
            if(ids!=null&&ids.length<=12)for(long id:ids)all.stream().filter(p->p.id()==id).findFirst().ifPresent(selection::add);
            if(selection.isEmpty()){
                for(var p:all)if(p.favorite()&&selection.size()<6)selection.add(p);
                if(selection.isEmpty()){
                    status.setText("从几张喜欢的照片开始");
                    var empty=column(this);content(empty);
                    var row=new LinearLayout(this);empty.addView(row);
                    var pick=addAction(this,row);pick.setText("＋  挑选精选照片");pick.setOnClickListener(v->choose());
                    choose();return;
                }
            }
            build();
        });
    }
    /** 确定本次操作的候选。 */
    private void choose(){
        EventDialogs.photos(this,"挑选 1–12 张照片",library,1,12,photos->{
            if(photos.isEmpty())return;
            selection.clear();selection.addAll(photos);build();
        });
    }
    /** 按输入内容构建编辑所需的数据。通过 Intent 的 selection 传递这次操作所需参数。 */
    private void build(){
        if(preview==null){
            var scroll=new ScrollView(this);var page=column(this);scroll.addView(page);content(scroll);
            preview=fullImage(this);
            preview.setMaxHeight(Math.max(dp(260),getResources().getDisplayMetrics().heightPixels-dp(366)));
            page.addView(preview,new LinearLayout.LayoutParams(-1,-2));
            preview.setOnClickListener(v->edit());
            var options=new LinearLayout(this);options.setPadding(0,dp(14),0,0);page.addView(options);
            for(int i=0;i<themes.length;i++){
                int at=i;var style=addAction(this,options);style.setText(themes[i]);style.setTextSize(14);tabs.add(style);
                style.setOnClickListener(v->{layout=at;refresh();});
            }
            LinearLayout adjust = new LinearLayout(this);
            adjust.setPadding(0, dp(8), 0, 0);
            page.addView(adjust);
            for (int i = 0; i < 3; i++) {
                var item = addAction(this, adjust);
                item.setTextSize(13);
                item.setTextColor(0xff434343);
                item.setBackground(roundedBackground(this, 0xfff5f3ee, 10));
                adjustments.add(item);
            }
            adjustments.get(0).setOnClickListener(v -> ChoiceSheet.show(this, "纸色与油墨", paletteNames,
                    palette, i -> { palette = i; refresh(); }));
            adjustments.get(1).setOnClickListener(v -> ChoiceSheet.show(this, "刊名字体", fontNames,
                    font, i -> { font = i; refresh(); }));
            adjustments.get(2).setOnClickListener(v -> ChoiceSheet.show(this, "主图焦点", "满版照片可向选定的边缘取景，白昼保留完整画面。",
                    focusNames, focus, i -> { focus = i; refresh(); }));
            var row=new HorizontalScrollView(this);strip=new LinearLayout(this);row.addView(strip);page.addView(row);
            var tools=new LinearLayout(this);page.addView(tools);
            var change=addAction(this,tools);change.setText("重新选片");change.setOnClickListener(v->choose());
            var type=addAction(this,tools);type.setText("编辑文字");type.setOnClickListener(v->edit());
            export=addAction(this,tools);export.setText("保存长图");export.setOnClickListener(v->save());
            action("制成动态唱片",()->startActivity(new android.content.Intent(this,YearJournalActivity.class)
                    .putExtra("selection",selection.stream().mapToLong(Photo::id).toArray())));
        }
        strip.removeAllViews();
        for(int i=0;i<selection.size();i++){
            int pos=i;var image=thumbnail(this,selection.get(i));
            var lp=new LinearLayout.LayoutParams(dp(62),dp(72));lp.setMargins(0,dp(12),dp(6),dp(12));strip.addView(image,lp);
            image.setOnClickListener(v->{if(pos!=0){Collections.swap(selection,0,pos);build();}});
        }
        refresh();
    }
    /** 打开当前内容的编辑界面。可从「刊名」、「手账短句」定位这段界面代码。 */
    private void edit(){
        var form=column(this);var name=new EditText(this);var note=new EditText(this);
        name.setText(headline);name.setHint("刊名");name.setSingleLine(true);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        note.setText(subtitle);note.setHint("手账短句");note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        form.addView(name);form.addView(note);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("封面文字").setView(form)
                .setNegativeButton("取消",null).setPositiveButton("排版",(d,w)->{
                    if(!name.getText().toString().isBlank())headline=name.getText().toString().trim();
                    subtitle=note.getText().toString().trim();refresh();
                }).show();
    }
    private record Draft(List<Photo> photos, String title, String note, int style, int palette, int font, int focus) {
        /** 确定当前版式的纸张底色。 */
        int paper(int base) { return palette == 0 ? base : papers[palette]; }
        /** 选择与模板相配的正文颜色。 */
        int ink(int base) { return palette == 0 ? base : inks[palette]; }
        /** 在标题区域内按字宽和行距绘制刊名，标题的绘制位置决定下面照片可用的起点。 */
        Typeface heading() {
            return switch (font) {
                case 1 -> Typeface.create("sans-serif-medium", Typeface.NORMAL);
                case 2 -> Typeface.create(Typeface.SERIF, Typeface.ITALIC);
                case 3 -> Typeface.MONOSPACE;
                default -> Typeface.SERIF;
            };
        }
    }

    /** 根据编辑器当前输入组织草稿。 */
    private Draft draft() {
        return new Draft(List.copyOf(selection), headline, subtitle, layout, palette, font, focus);
    }

    /** 根据当前草稿更新排版预览。请求编号递增后，只有编号一致的编辑结果才能覆盖现有画面。 */
    private void refresh(){
        int token=++revision;Draft draft=draft();export.setEnabled(false);
        adjustments.get(0).setText("配色 · " + paletteNames[palette]);
        adjustments.get(1).setText("字形 · " + fontNames[font]);
        adjustments.get(2).setText(layout == 1 ? "完整画面" : "焦点 · " + focusNames[focus]);
        adjustments.get(2).setEnabled(layout != 1);
        status.setText("正在排版…");
        for(int i=0;i<tabs.size();i++){
            tabs.get(i).setBackground(roundedBackground(this,i==layout?0xff1e3439:0xffecebe5,24));
            tabs.get(i).setTextColor(i==layout?Color.WHITE:0xff263437);
        }
        run(()->render(draft,720),picture->{
            if(token!=revision){picture.recycle();return;}
            preview.setImageBitmap(picture);export.setEnabled(!saving);
            status.setText(selection.size()+" 张  ·  点缩略图换主图，点画面改文字");
        },error->{if(token==revision)status.setText(errorMessage(error));});
    }
    /** 已有导出任务时跳过本次点击，否则冻结当前编辑选项并执行导出。不论执行成功或失败，结束时恢复可操作状态。 */
    private void save(){
        if(saving)return;
        saving=true;export.setEnabled(false);var snapshot=draft();status.setText("正在导出…");
        run(()->{
            Bitmap rendered=render(snapshot,1440);
            try{return MediaOutput.image(this,"journal_"+System.currentTimeMillis()+".jpg","image/jpeg",out->{
                if(!rendered.compress(Bitmap.CompressFormat.JPEG,94,out))throw new java.io.IOException();
            });}finally{rendered.recycle();}
        },uri->{saving=false;export.setEnabled(true);status.setText("已保存到相册 · Pictures/MemoFrame");},
        error->{saving=false;export.setEnabled(true);status.setText(errorMessage(error));});
    }
    /** 针对画报当前图片区域选取和绘制照片，保留封面文字所需空间。 */
    private void photo(Canvas c, Photo p, int left, int top, int width, int height, boolean fit) throws Exception {
        photo(c, p, left, top, width, height, fit, 0);
    }

    /** 针对画报当前图片区域选取和绘制照片，保留封面文字所需空间。 */
    private void photo(Canvas c, Photo p, int left, int top, int width, int height, boolean fit, int focus) throws Exception {
        var pic=PhotoBitmaps.decode(getContentResolver(),p.uri(getFilesDir()),Math.min(1800,c.getWidth()*width/1000+300));
        try{
            float x=width/(float)pic.getWidth(),y=height/(float)pic.getHeight();
            float scale=fit?Math.min(x,y):Math.max(x,y);
            float overflowX = width - scale * pic.getWidth();
            float overflowY = height - scale * pic.getHeight();
            float dx = overflowX * (focus == 3 ? 0f : focus == 4 ? 1f : .5f);
            float dy = overflowY * (focus == 1 ? 0f : focus == 2 ? 1f : .5f);
            int saved=c.save();c.clipRect(left,top,left+width,top+height);
            c.drawBitmap(pic,null,new RectF(left+dx,top+dy,left+dx+scale*pic.getWidth(),top+dy+scale*pic.getHeight()),new Paint(Paint.FILTER_BITMAP_FLAG));
            c.restoreToCount(saved);
        }finally{pic.recycle();}
    }
    /** 用最新的编辑参数生成可显示的预览，操作完成前后同步页面可用状态。 */
    private Bitmap render(Draft draft,int width)throws Exception{
        boolean white=draft.style()==1,dark=draft.style()==2;
        var photos=draft.photos();int n=photos.size();
        if(n<1||n>12)throw new IllegalArgumentException("请选择 1 到 12 张照片");
        if (draft.style() == 3) return printEdition(draft, width);
        int height=(n==1?1110:1500)+Math.max(0,(n-2)/3)*390;
        Bitmap result=Bitmap.createBitmap(width,width*height/1000,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(result);c.scale(width/1000f,width/1000f);
        int ink=draft.ink(dark?0xfff4e9d6:0xff172c36);
        c.drawColor(draft.paper(dark?0xff102431:0xfff9f6ee));
        Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        if(white)photo(c,photos.get(0),54,210,892,610,true);
        else{
            photo(c,photos.get(0),0,0,1000,824,false,draft.focus());
            pen.setShader(new LinearGradient(0,0,0,790,new int[]{0x99121d27,0x050d2138,0xad112030},null,Shader.TileMode.CLAMP));
            c.drawRect(0,0,1000,824,pen);pen.setShader(null);
            if(!dark){
                Path edge=new Path();edge.moveTo(0,741);edge.lineTo(415,817);edge.lineTo(1000,713);
                edge.lineTo(1000,830);edge.lineTo(0,830);edge.close();
                pen.setColor(draft.paper(0xfff9f6ee));c.drawPath(edge,pen);
            }
        }
        pen.setColor(white?ink:Color.WHITE);pen.setTextSize(24);pen.setLetterSpacing(.16f);
        pen.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        c.drawText("MEMOFRAME    /    "+photos.get(0).date().getYear(),55,70,pen);
        pen.setLetterSpacing(0);pen.setTypeface(draft.heading());pen.setTextSize(82);
        while(pen.measureText(draft.title())>884&&pen.getTextSize()>23)pen.setTextSize(pen.getTextSize()-1);
        c.drawText(draft.title(),52,white?170:680,pen);
        pen.setColor(ink);pen.setTextSize(32);
        var line=new android.text.TextPaint(pen);
        var paragraph=android.text.StaticLayout.Builder.obtain(draft.note(),0,draft.note().length(),line,875)
                .setMaxLines(4).setEllipsize(android.text.TextUtils.TruncateAt.END).build();
        c.save();c.translate(56,850);paragraph.draw(c);c.restore();
        int offset=1030;
        for(int i=1;i<n;i+=3){
            int count=Math.min(3,n-i),x=54;
            for(int k=0;k<count;k++){
                int w=count==1?892:count==2?438:(k==1?340:260);
                int y=offset+(k==1&&!white?38:0);
                photo(c,photos.get(i+k),x,y,w,307,white);
                x+=w+16;
            }
            offset+=390;
        }
        pen.setStrokeWidth(2);c.drawLine(54,height-111,946,height-111,pen);
        pen.setTextSize(23);pen.setLetterSpacing(.07f);c.drawText("FIELD NOTES     /     "+photos.get(0).date(),54,height-54,pen);
        pen.setTextAlign(Paint.Align.RIGHT);c.drawText(n+"   FRAMES",945,height-54,pen);
        return result;
    }

    // A full page cover followed by asymmetric two-photo spreads on the same paper.
    /** 针对当前画报草稿生成可输出的版面，按纸面区域组合选片与刊名。 */
    private Bitmap printEdition(Draft draft, int width) throws Exception {
        var photos = draft.photos();
        int count = photos.size();
        int height = (draft.note().isBlank() ? 1320 : 1490) + (count / 2) * 580;
        Bitmap sheet = Bitmap.createBitmap(width, width * height / 1000, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(sheet);
            canvas.scale(width / 1000f, width / 1000f);
            canvas.drawColor(draft.paper(0xfffbf9f3));
            Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            ink.setColor(draft.ink(0xff1b201e));
            ink.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            ink.setTextSize(21);
            ink.setLetterSpacing(.13f);
            canvas.drawText("PHOTOGRAPHIC   JOURNAL", 56, 69, ink);
            ink.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("VOL.   " + photos.get(0).date().getYear(), 944, 69, ink);
            ink.setTextAlign(Paint.Align.LEFT);
            canvas.drawLine(56, 98, 944, 98, ink);
            ink.setTypeface(draft.heading());
            ink.setLetterSpacing(-.025f);
            ink.setTextSize(138);
            String title = draft.title().replace('\n',' ');
            while (ink.measureText(title) > 880 && ink.getTextSize() > 16) ink.setTextSize(ink.getTextSize()-1);
            canvas.drawText(title, 51, 260, ink);
            photo(canvas, photos.get(0), 56, 324, 888, 790, false, draft.focus());
            ink.setTextSize(29);
            ink.setLetterSpacing(0);
            var note = new android.text.TextPaint(ink);
            var lines = android.text.StaticLayout.Builder.obtain(draft.note(), 0, draft.note().length(), note, 886)
                    .setMaxLines(4).setEllipsize(android.text.TextUtils.TruncateAt.END).build();
            int save = canvas.save();
            canvas.translate(56, 1162);
            lines.draw(canvas);
            canvas.restoreToCount(save);
            int top = draft.note().isBlank() ? 1180 : 1350;
            for (int i = 1; i < count; i += 2) {
                boolean solo = i + 1 == count;
                boolean wideLeft = i % 4 == 1;
                int leftWidth = solo ? 888 : wideLeft ? 540 : 322;
                photo(canvas, photos.get(i), 56, top, leftWidth, 490, false);
                if (!solo) photo(canvas, photos.get(i + 1), 82 + leftWidth, top + 48, 862 - leftWidth, 442, false);
                top += 580;
            }
            canvas.drawLine(56, height-112, 944, height-112, ink);
            ink.setTextSize(24);
            canvas.drawText(photos.get(0).date().toString(), 56, height-58, ink);
            ink.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("MEMOFRAME    /    " + count + " FRAMES", 944, height-58, ink);
            return sheet;
        } catch (Exception error) {
            sheet.recycle();
            throw error;
        }
    }
}
