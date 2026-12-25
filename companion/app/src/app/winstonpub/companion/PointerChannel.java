package app.winstonpub.companion;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import javax.net.ssl.SSLSocket;

/** Low-latency, pinned TLS pointer channel. Moves are coalesced; clicks retain order. */
final class PointerChannel {
    private final String host,token,pin;
    private final Object lock=new Object();
    private final ArrayDeque<int[]> clicks=new ArrayDeque<>();
    private int dx,dy;
    private boolean closed;
    private volatile Socket socket;
    PointerChannel(String host,String token,String pin) {
        this.host=host;this.token=token;this.pin=pin;
        Thread t=new Thread(this::run,"wptv-pointer");t.setDaemon(true);t.start();
    }
    void move(int x,int y,boolean click) {
        synchronized(lock) {
            if(closed)return;
            dx=Math.max(-500,Math.min(500,dx+x));dy=Math.max(-500,Math.min(500,dy+y));
            if(click) {
                if(clicks.size()<8) clicks.add(new int[]{dx,dy});
                dx=dy=0;
            }
            lock.notifyAll();
        }
    }
    void close() {
        synchronized(lock){closed=true;lock.notifyAll();}
        Socket s=socket;if(s!=null)try{s.close();}catch(IOException ignored){}
    }
    private void run() {
        while(true) {
            synchronized(lock){if(closed)return;}
            try(SSLSocket s=(SSLSocket)SecureTransport.client(pin).getSocketFactory().createSocket()) {
                socket=s;
                String[] address=host.split(":");
                s.connect(new InetSocketAddress(address[0],Integer.parseInt(address[1])),3000);
                s.setTcpNoDelay(true);s.setSoTimeout(5000);s.startHandshake();
                OutputStream raw=s.getOutputStream();
                raw.write(("GET /pointer-stream HTTP/1.1\r\nHost: "+host+
                    "\r\nX-Winston-Token: "+token+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));raw.flush();
                InputStream in=s.getInputStream();
                ByteArrayOutputStream headers=new ByteArrayOutputStream();
                int b,tail=0;
                while((b=in.read())!=-1 && headers.size()<4096) {
                    headers.write(b);tail=(tail<<8)|b;if(tail==0x0d0a0d0a)break;
                }
                if(!headers.toString("US-ASCII").startsWith("HTTP/1.1 200")) throw new IOException("Pointer rejected");
                DataOutputStream out=new DataOutputStream(raw);
                while(true) {
                    int x,y,click;
                    synchronized(lock) {
                        if(closed)return;
                        if(dx==0 && dy==0 && clicks.isEmpty()) lock.wait(5000);
                        if(closed)return;
                        if(!clicks.isEmpty()) {int[] p=clicks.removeFirst();x=p[0];y=p[1];click=1;}
                        else {x=dx;y=dy;dx=dy=0;click=0;}
                    }
                    out.writeShort(x);out.writeShort(y);out.writeByte(click);out.flush();
                    // Bound network traffic to display-rate updates while accumulating movement.
                    Thread.sleep(16);
                }
            } catch(Exception e) {
                synchronized(lock) {
                    if(closed)return;
                    dx=dy=0;clicks.clear();
                    try{lock.wait(500);}catch(InterruptedException stop){return;}
                }
            } finally {socket=null;}
        }
    }
}
