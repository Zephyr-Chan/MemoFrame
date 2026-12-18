package com.memoframe.app;

import android.graphics.*;
import android.media.*;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.Random;

/** Copy to the androidTest package and run explicitly on an emulator to regenerate both demos. */
public final class LandscapeClips {
    static final int W=540, H=960, FPS=24, FRAMES=144;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Canvas canvas;

    private void fade(int top,int bottom,int a,int b) {
        paint.setShader(new LinearGradient(0,top,0,bottom,a,b,Shader.TileMode.CLAMP));
        canvas.drawRect(0,top,W,bottom,paint);
        paint.setShader(null);
    }
    private void dot(float x,float y,float r,int c){
        paint.setColor(c);
        canvas.drawCircle(x,y,r,paint);
    }
    private void line(double x,double y,double u,double v,float w,int c){
        paint.setStrokeWidth(w);
        paint.setColor(c);
        canvas.drawLine((float)x,(float)y,(float)u,(float)v,paint);
    }
    private void triangle(float x,float y,float u,float v,float s,float t,int c) {
        Path p=new Path();
        p.moveTo(x,y);p.lineTo(u,v);p.lineTo(s,t);p.close();paint.setColor(c);canvas.drawPath(p,paint);
    }

    private void frame(boolean night,double t) {
        double phase=2*Math.PI*t;
        Random r=new Random(379);
        fade(0,584,night?0xff0a1839:0xff627da8,night?0xff6bbec8:0xffffb689);
        fade(395,589,night?0x0019dca9:0x00ffd099,night?0xffe0b8d8:0xffffda91);
        if(night) for(int i=0;i<330;i++){
            float x=r.nextInt(W), y=r.nextInt(455);
            dot(x,y,r.nextFloat()*1.45f,((int)(160+85*Math.sin(phase*(i%3+1)+i))<<24)|0xefffff);
        }
        int sun=night?0xffe6f6ff:0xffffefb3;
        float sx=night?364:185,sy=night?277:396;
        for(int i=1;i<35;i++)dot(sx,sy,64+i*4,(sun&0xffffff)|0x03_000000);
        dot(sx,sy,65,sun);
        for(int i=0;i<33;i++) {
            float x=(float)((r.nextInt(850)+t*850)%850)-142,y=r.nextInt(276)+202;
            line(x,y,x+r.nextInt(154),y,1+r.nextFloat()*4,night?0x15daf4ff:0x32fff1ce);
        }
        for(int i=0;i<3;i++){
            Path p=new Path();p.moveTo(-5,590);
            for(int x=-5;x<=W+5;x+=2){
                double k=x+14*i*Math.sin(phase);
                double y=505+i*35+40*Math.cos(k*.011+1.7*i)+15*Math.sin(k*.03+2*i)
                        +5*Math.sin(k*.1)+r.nextDouble()*2;
                p.lineTo(x,(float)y);
            }
            p.lineTo(W+5,600);p.close();
            paint.setColor((night?new int[]{0xff59769e,0xff325574,0xff153751}:new int[]{0xffc4837b,0xff905971,0xff503c62})[i]);
            canvas.drawPath(p,paint);
        }
        fade(589,H,night?0xff75b2c7:0xffffbe87,night?0xff0a2342:0xff513c67);
        for(int i=0;i<1800;i++){
            float x=r.nextInt(W),y=r.nextInt(370)+590;
            float wavelength=3+(y-590)*.045f;
            double wave=Math.sin(phase*2+x*.035+y*.19);
            double xx=x+wave*wavelength;
            boolean lit=Math.abs(xx-sx)<r.nextDouble()*(25+(y-590)*.37);
            line(xx,y,xx+r.nextDouble()*wavelength*2,y, .9f+(y-590)*.003f,
                    lit?(night?0x87edffff:0xbaffefae):i%2==0?0x24452659:0x3bedeeef);
        }
        if(!night) {
            float x=278+(float)(t*88), y=704+(float)Math.sin(phase*2)*3;
            triangle(x-44,y,x+41,y,x+14,y+12,0xff362945);
            line(x,y,x,y-108,3,0xff362945);
            triangle(x-4,y-98,x-6,y-8,x-44,y-8,0xfff6ded2);
            triangle(x+4,y-77,x+4,y-8,x+28,y-8,0xffe2957b);
            for(int i=0;i<6;i++){
                double bx=116+i*37+126*t, by=241+29*Math.sin(1.3*i+t*3),wing=Math.sin(phase*4+i)*6;
                line(bx-11,by+wing,bx,by+2,2,0xff453249);line(bx+11,by+wing,bx,by+2,2,0xff453249);
            }
        } else {
            for(int i=0;i<16;i++){
                float x=(i%2==0?0:W)+(float)(Math.sin(i*1.6)*86),base=915+r.nextInt(100);
                float size=r.nextInt(195)+92;
                for(int n=0;n<7;n++) {
                    float y=base-size+n*size*.12f,w=size*(.07f+n*.021f);
                    triangle(x,y,x-w,y+.28f*size,x+w,y+.28f*size,0xff091d32);
                }
            }
            for(int i=0;i<80;i++) {
                float x=(float)(r.nextInt(W)+13*Math.sin(phase+i));
                float y=(float)(r.nextInt(420)+580+17*Math.cos(phase*2+i));
                dot(x,y,(float)(1.4+.9*Math.cos(phase*2+i)),0xc2e2ffd4);
            }
        }
    }

    @org.junit.Test public void generate() throws Exception {
        for(boolean night:new boolean[]{false,true})encode(night);
    }
    private void encode(boolean night)throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File file=new File(context.getCacheDir(),night?"lake.mp4":"sail.mp4");
        var fmt=MediaFormat.createVideoFormat("video/avc",W,H);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE,3200000);
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE,FPS);
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,2);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        var enc=MediaCodec.createEncoderByType("video/avc");
        var out=new MediaMuxer(file.toString(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        var bmp=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
        canvas=new Canvas(bmp);
        int[] rgb=new int[W*H];
        enc.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        int n=0,track=-1;
        var info=new MediaCodec.BufferInfo();
        while(true) {
            int k=n>FRAMES?-1:enc.dequeueInputBuffer(10000);
            if(k>=0) {
                if(n==FRAMES)enc.queueInputBuffer(k,0,0,n*1000000L/FPS,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                else {
                    frame(night,(double)n/FRAMES);
                    bmp.getPixels(rgb,0,W,0,0,W,H);
                    var planes=enc.getInputImage(k).getPlanes();
                    for(int c=0;c<3;c++){
                        var p=planes[c];var buffer=p.getBuffer();
                        int step=c==0?1:2, stride=p.getRowStride(), pixel=p.getPixelStride();
                        for(int y=0;y<H;y+=step)for(int x=0;x<W;x+=step){
                            int color=rgb[y*W+x],r=Color.red(color),g=Color.green(color),b=Color.blue(color);
                            int value=c==0?16+((66*r+129*g+25*b+128)>>8)
                                    :c==1?128+((-38*r-74*g+112*b+128)>>8):128+((112*r-94*g-18*b+128)>>8);
                            buffer.put(y/step*stride+x/step*pixel,(byte)value);
                        }
                    }
                    enc.queueInputBuffer(k,0,W*H*3/2,n*1000000L/FPS,0);
                }
                n++;
            }
            int slot=enc.dequeueOutputBuffer(info,10000);
            if(slot==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {track=out.addTrack(enc.getOutputFormat());out.start();}
            if(slot>=0) {
                if(info.size>0 && (info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)
                    out.writeSampleData(track,enc.getOutputBuffer(slot),info);
                enc.releaseOutputBuffer(slot,false);
                if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0) break;
            }
        }
        enc.stop();enc.release();out.stop();out.release();bmp.recycle();
    }
}
