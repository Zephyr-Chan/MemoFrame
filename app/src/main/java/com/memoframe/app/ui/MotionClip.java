package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.*;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** 从动态媒体读取片段，供剪辑和动图导出使用。 */
final class MotionClip implements AutoCloseable {
    private final MediaMetadataRetriever reader=new MediaMetadataRetriever();
    private final File source;
    final long duration;
    private final int sourceWidth,sourceHeight;
    /** 创建 MotionClip，保存context、input、embedded供后续方法使用。 */
    MotionClip(Context context,Uri input,boolean embedded)throws Exception{
        source=File.createTempFile("cut_",".mp4",context.getCacheDir());
        try{
            try(var stream=context.getContentResolver().openInputStream(input);var out=new FileOutputStream(source)){
                if(stream==null)throw new IOException();
                byte[] part=new byte[65536];int read;
                while((read=stream.read(part))!=-1){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(source.getUsableSpace()<read+32L*1024*1024)
                        throw new IllegalArgumentException("设备空间不足，无法暂存视频");
                    out.write(part,0,read);
                }
            }
            if(embedded)extract();
            reader.setDataSource(source.getAbsolutePath());
            duration=Long.parseLong(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            String rotation=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            int angle=rotation==null?0:Integer.parseInt(rotation);
            int w=Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h=Integer.parseInt(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            sourceWidth=angle%180==0?w:h;sourceHeight=angle%180==0?h:w;
            if(duration<100||Math.min(w,h)<1)throw new IllegalArgumentException("视频太短或无法解码");
        }catch(Exception e){close();throw e;}
    }
    /** 选定视频轨道并按时间范围提取，输出可供预览和转码的片段。 */
    private void extract()throws IOException{
        try(var file=new RandomAccessFile(source,"rw")){
            byte[] head=new byte[(int)Math.min(1024*1024,file.length())];file.readFully(head);
            var xml=new String(head,StandardCharsets.ISO_8859_1);
            var m=Pattern.compile("(?:MicroVideoOffset|Item:Length)\\s*=\\s*[\"']([0-9]{1,12})").matcher(xml);
            while(m.find()){
                long length=Long.parseLong(m.group(1)),offset=file.length()-length;
                if(length<16||offset<2)continue;
                file.seek(offset+4);if(file.readInt()!=0x66747970)continue;
                byte[] buf=new byte[65536];
                for(long done=0;done<length;){
                    file.seek(offset+done);int count=file.read(buf,0,(int)Math.min(buf.length,length-done));
                    if(count<1)throw new EOFException();
                    file.seek(done);file.write(buf,0,count);done+=count;
                }
                file.setLength(length);return;
            }
            throw new IllegalArgumentException("未找到内嵌 MP4。若实况为照片和视频两个文件，请选择配对视频。");
        }
    }
    /** 结合原始尺寸和方向计算输出宽高。 */
    private int[] dimensions(int edge){
        double scale=Math.min(1,edge/(double)Math.max(sourceWidth,sourceHeight));
        return new int[]{Math.max(16,(int)(sourceWidth*scale)/16*16),Math.max(16,(int)(sourceHeight*scale)/16*16)};
    }
    /** 在指定时间位置取得用于预览或导出的画面。 */
    synchronized Bitmap frame(long ms,int width,int height){
        if(closed)throw new android.os.OperationCanceledException();
        var raw=reader.getScaledFrameAtTime(Math.max(0,Math.min(duration-1,ms))*1000,MediaMetadataRetriever.OPTION_CLOSEST,width,height);
        if(raw==null)throw new IllegalArgumentException("无法解码该帧，请更换视频或时间段");
        Bitmap scaled=Bitmap.createScaledBitmap(raw,width,height,true);if(scaled!=raw)raw.recycle();
        return scaled;
    }
    /** 在预览尺寸下绘制当前内容，供用户确认后再导出大图。 */
    Bitmap preview(long ms){int[] size=dimensions(512);return frame(ms,size[0],size[1]);}
    /**
     * 在所选时间段依次取帧，将帧交给动图编码器输出。
     * 通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。
     */
    void gif(OutputStream out,long start,long len,android.os.CancellationSignal signal)throws Exception{
        int[] size=dimensions(384);
        LoopGif gif=new LoopGif(out,size[0],size[1]);
        for(long time=0;time<len;time+=100){
            signal.throwIfCanceled();
            var bitmap=frame(start+time,size[0],size[1]);
            try{gif.frame(bitmap);}finally{bitmap.recycle();}
        }
        gif.finish();
    }
    /** 将用户选择的片段和封面写入动态照片成品。通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。 */
    void motion(Context context,OutputStream out,long start,long len,long cover,android.os.CancellationSignal signal)throws Exception{
        File video=File.createTempFile("motion_",".mp4",context.getCacheDir());
        try{
            int[] size=dimensions(720);
            encode(video,start,len,size[0],size[1],signal);
            signal.throwIfCanceled();
            int[] still=dimensions(1440);
            var poster=frame(cover,still[0],still[1]);
            var jpeg=new ByteArrayOutputStream();
            try{poster.compress(Bitmap.CompressFormat.JPEG,94,jpeg);}finally{poster.recycle();}
            byte[] image=jpeg.toByteArray();
            byte[] xmp=metadata(video.length(),(cover-start)*1000);
            var output=new DataOutputStream(out);
            output.writeShort(0xffd8);output.writeShort(0xffe1);output.writeShort(xmp.length+2);
            output.write(xmp);output.write(image,2,image.length-2);
            try(var in=new FileInputStream(video)){
                byte[] chunk=new byte[32768];int read;
                while((read=in.read(chunk))!=-1)out.write(chunk,0,read);
            }
        }finally{video.delete();}
    }
    /** 读取视频时长、画幅和旋转信息，为时间刻度和输出尺寸提供依据。 */
    static byte[] metadata(long bytes,long timestamp){
        String xml="http://ns.adobe.com/xap/1.0/\0"+
            "<x:xmpmeta xmlns:x='adobe:ns:meta/'><rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>"+
            "<rdf:Description rdf:about='' xmlns:Camera='http://ns.google.com/photos/1.0/camera/' "+
            "xmlns:Container='http://ns.google.com/photos/1.0/container/' xmlns:Item='http://ns.google.com/photos/1.0/container/item/' "+
            "Camera:MotionPhoto='1' Camera:MotionPhotoVersion='1' Camera:MotionPhotoPresentationTimestampUs='"+timestamp+"'>"+
            "<Container:Directory><rdf:Seq><rdf:li rdf:parseType='Resource'><Container:Item Item:Mime='image/jpeg' Item:Semantic='Primary' Item:Length='0' Item:Padding='0'/></rdf:li>"+
            "<rdf:li rdf:parseType='Resource'><Container:Item Item:Mime='video/mp4' Item:Semantic='MotionPhoto' Item:Length='"+bytes+"'/></rdf:li>"+
            "</rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>";
        return xml.getBytes(StandardCharsets.UTF_8);
    }
    /** 将选定的帧序列编码为目标媒体文件。通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。 */
    private void encode(File output,long start,long length,int width,int height,android.os.CancellationSignal signal)throws Exception{
        var format=MediaFormat.createVideoFormat("video/avc",width,height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        format.setInteger(MediaFormat.KEY_FRAME_RATE,15);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
        format.setInteger(MediaFormat.KEY_BIT_RATE,2_800_000);
        MediaCodec codec=MediaCodec.createEncoderByType("video/avc");
        try{
            codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();
            MediaMuxer mux=new MediaMuxer(output.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            try{
                int count=(int)Math.max(1,Math.round(length*.015)),index=0,track=-1;
                MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long last=android.os.SystemClock.elapsedRealtime();
                while(true){
                    signal.throwIfCanceled();
                    if(android.os.SystemClock.elapsedRealtime()-last>15000)throw new IOException("编码超时");
                    int slot=index>count?-1:codec.dequeueInputBuffer(10000);
                    if(slot>=0){
                        long us=index*1_000_000L/15;
                        if(index==count)codec.queueInputBuffer(slot,0,0,us,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        else{
                            Bitmap pic=frame(start+us/1000,width,height);
                            try{
                                Image input=codec.getInputImage(slot);
                                if(input==null)throw new IllegalArgumentException("本机编码器不支持此格式");
                                fill(pic,input.getPlanes());
                            }finally{pic.recycle();}
                            codec.queueInputBuffer(slot,0,width*height*3/2,us,0);
                        }
                        last=android.os.SystemClock.elapsedRealtime();index++;
                    }
                    int out=codec.dequeueOutputBuffer(info,10000);
                    if(out==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=mux.addTrack(codec.getOutputFormat());mux.start();}
                    if(out<0)continue;
                    if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)mux.writeSampleData(track,codec.getOutputBuffer(out),info);
                    codec.releaseOutputBuffer(out,false);
                    if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
                }
                mux.stop();
            }finally{mux.release();}
        }finally{codec.release();}
    }
    /** 把当前帧的数据填入编码器需要的缓冲区。 */
    private static void fill(Bitmap image,Image.Plane[] planes){
        int w=image.getWidth(),h=image.getHeight();int[] row=new int[w];
        var yPlane=planes[0].getBuffer();var u=planes[1].getBuffer();var v=planes[2].getBuffer();
        for(int y=0;y<h;y++){
            image.getPixels(row,0,w,0,y,w,1);
            for(int x=0;x<w;x++){
                int p=row[x],r=p>>16&255,g=p>>8&255,b=p&255;
                yPlane.put(y*planes[0].getRowStride()+x*planes[0].getPixelStride(),(byte)(16+((66*r+129*g+25*b+128)>>8)));
                if((y&1)==0&&(x&1)==0){
                    u.put(y/2*planes[1].getRowStride()+x/2*planes[1].getPixelStride(),(byte)(128+((-38*r-74*g+112*b+128)>>8)));
                    v.put(y/2*planes[2].getRowStride()+x/2*planes[2].getPixelStride(),(byte)(128+((112*r-94*g-18*b+128)>>8)));
                }
            }
        }
    }
    private boolean closed;
    /** 释放本次使用的资源。 */
    @Override public synchronized void close(){
        if(closed)return;
        closed=true;try{reader.release();}catch(Exception ignored){}source.delete();
    }
}
