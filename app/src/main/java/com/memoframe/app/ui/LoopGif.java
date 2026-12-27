package com.memoframe.app.ui;

import android.graphics.Bitmap;
import java.io.*;

/** 把连续画面编码成循环动图，供动态创作导出。 */
final class LoopGif {
    private final OutputStream output;
    private final int width,height;
    private final byte[] block=new byte[255];
    private int size,bits,buffer;
    /** 创建 LoopGif，保存stream、w、h供后续方法使用。 */
    LoopGif(OutputStream stream,int w,int h)throws IOException{
        output=stream;width=w;height=h;
        output.write("GIF89a".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        little(w);little(h);output.write(247);little(0);
        for(int i=0;i<256;i++){
            output.write((i>>5)*255/7);output.write(((i>>2)&7)*255/7);output.write((i&3)*85);
        }
        output.write(new byte[]{33,(byte)255,11});
        output.write("NETSCAPE2.0".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        output.write(new byte[]{3,1,0,0,0});
    }
    /** 按低字节在前的顺序写入尺寸或时间字段。 */
    private void little(int n)throws IOException{output.write(n);output.write(n>>8);}
    /** 把缓存里已经生成的数据写入输出流。 */
    private void flush()throws IOException{
        if(size>0){output.write(size);output.write(block,0,size);size=0;}
    }
    /** 向动图输出缓冲写入一个编码单元。 */
    private void emit(int code)throws IOException{
        buffer|=code<<bits;bits+=9;
        while(bits>=8){
            block[size++]=(byte)buffer;buffer>>>=8;bits-=8;
            if(size==255)flush();
        }
    }
    /** 将一帧的颜色数据编码到 GIF 数据流，保留帧间延时供循环播放。 */
    void frame(Bitmap frame)throws IOException{
        output.write(new byte[]{33,(byte)249,4,4,10,0,0,0,44});
        little(0);little(0);little(width);little(height);output.write(0);output.write(8);
        int[] row=new int[width];int remaining=0;
        // Clear before the decoder grows its 9-bit dictionary. Stream scanlines to bound memory.
        for(int y=0;y<height;y++){
            frame.getPixels(row,0,width,0,y,width,1);
            for(int pixel:row){
                if(remaining==0){emit(256);remaining=250;}
                emit(((pixel>>16)&224)|((pixel>>11)&28)|((pixel>>6)&3));remaining--;
            }
        }
        emit(257);
        if(bits>0)block[size++]=(byte)buffer;
        flush();bits=buffer=0;output.write(0);
    }
    /** 写入结束标记并收尾输出，具体执行交给 write。 */
    void finish()throws IOException{output.write(59);}
}
