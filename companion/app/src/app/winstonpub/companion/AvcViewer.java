package app.winstonpub.companion;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.view.Surface;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** Reads Annex-B AVC from screenrecord. One decoder is used per viewing session. */
final class AvcViewer {
    private final int width,height;
    AvcViewer(int width,int height){this.width=width;this.height=height;}
    interface State { boolean running(); void firstFrame(); }
    private static final byte[] START={0,0,0,1};
    private MediaCodec codec;
    private final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
    private byte[] sps,pps;
    private final ByteArrayOutputStream au=new ByteArrayOutputStream();
    private boolean picture;
    private volatile boolean decoding;
    private Thread output;
    private long timestamp;

    void play(InputStream source,Surface surface,State state) throws IOException {
        try {
            byte[] chunk=new byte[32768], nal=new byte[65536];
            int zeros=0,size=0,count;boolean started=false;
            while(state.running() && (count=source.read(chunk))!=-1) {
                for(int i=0;i<count;i++) {
                    int b=chunk[i]&255;
                    if(b==0) {zeros++;continue;}
                    if(b==1 && zeros>=2) {
                        if(started && size>0) unit(java.util.Arrays.copyOf(nal,size),surface,state);
                        size=0;started=true;zeros=0;continue;
                    }
                    if(started) {
                        int required=size+zeros+1;
                        if(required>4*1024*1024) throw new IOException("AVC unit too large");
                        if(required>nal.length) nal=java.util.Arrays.copyOf(nal,Math.max(required,nal.length*2));
                        while(zeros-->0) nal[size++]=0;
                        nal[size++]=(byte)b;
                        if(size==2 && picture) {
                            int type=nal[0]&31;
                            if((type==1 || type==5) && (nal[1]&0x80)!=0) {
                                submit(surface,state);au.reset();picture=false;
                            }
                        }
                    }
                    zeros=0;
                }
            }
        } finally {
            if(codec!=null) {
                decoding=false;
                if(output!=null) try {output.join(300);} catch(InterruptedException e){Thread.currentThread().interrupt();}
                try {codec.stop();} catch(RuntimeException ignored) {}
                codec.release();codec=null;
            }
        }
    }

    private static byte[] prefixed(byte[] nal) {
        byte[] result=new byte[nal.length+4];
        System.arraycopy(START,0,result,0,4);
        System.arraycopy(nal,0,result,4,nal.length);
        return result;
    }
    private void unit(byte[] nal,Surface surface,State state) throws IOException {
        int type=nal[0]&31;
        if(type==7) {sps=prefixed(nal);return;}
        if(type==8) {pps=prefixed(nal);return;}
        if(type!=1 && type!=5) return;
        if(nal.length<2) return;
        au.write(START);au.write(nal);picture=true;
        if(au.size()>4*1024*1024) throw new IOException("AVC frame too large");
    }
    private void submit(Surface surface,State state) throws IOException {
        if(codec==null) {
            if(sps==null || pps==null) return;
            MediaFormat f=MediaFormat.createVideoFormat("video/avc",width,height);
            f.setByteBuffer("csd-0",ByteBuffer.wrap(sps));
            f.setByteBuffer("csd-1",ByteBuffer.wrap(pps));
            codec=MediaCodec.createDecoderByType("video/avc");
            codec.configure(f,surface,null,0);codec.start();
            decoding=true;
            output=new Thread(()->{
                boolean shown=false;
                try {
                    while(decoding && state.running()) {
                        int index=codec.dequeueOutputBuffer(info,10000);
                        if(index<0) continue;
                        // Render only the newest already-decoded frame.
                        int newer;
                        while((newer=codec.dequeueOutputBuffer(info,0))>=0) {
                            codec.releaseOutputBuffer(index,false);index=newer;
                        }
                        codec.releaseOutputBuffer(index,true);
                        if(!shown) {shown=true;state.firstFrame();}
                    }
                } catch(RuntimeException ignored) {decoding=false;}
            },"wptv-video-output");
            output.start();
        }
        byte[] data=au.toByteArray();
        int index=codec.dequeueInputBuffer(10000);
        while(index<0 && decoding && state.running()) index=codec.dequeueInputBuffer(10000);
        if(index>=0) {
            ByteBuffer input=codec.getInputBuffer(index);
            if(input==null || input.capacity()<data.length) throw new IOException("AVC buffer too small");
            input.clear();input.put(data);
            codec.queueInputBuffer(index,0,data.length,++timestamp*33333,0);
        }
    }
}
