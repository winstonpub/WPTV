package app.winstonpub.companion;

import android.content.Context;
import java.io.*;
import java.net.Proxy;
import java.net.URL;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.*;
import java.security.spec.*;
import java.util.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

/** Local TLS identity and certificate pinning. Never send pairing credentials before pin verification. */
final class SecureTransport {
    private static byte[] der(int tag, byte[] value) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream(); b.write(tag);
        int n=value.length;
        if(n<128) b.write(n); else {
            int count=0; for(int v=n;v>0;v>>=8) count++;
            b.write(128|count); for(int i=count-1;i>=0;i--) b.write(n>>(8*i));
        }
        b.write(value); return b.toByteArray();
    }
    private static byte[] join(byte[]... parts) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream(); for(byte[] p:parts) b.write(p); return b.toByteArray();
    }
    private static byte[] hexBytes(String h) {
        byte[] b=new byte[h.length()/2]; for(int i=0;i<b.length;i++) b[i]=(byte)Integer.parseInt(h.substring(2*i,2*i+2),16); return b;
    }
    static String hex(byte[] b) {
        StringBuilder s=new StringBuilder(); for(byte v:b) s.append(String.format(Locale.US,"%02x",v&255)); return s.toString();
    }
    static String hash(byte[] b) throws GeneralSecurityException { return hex(MessageDigest.getInstance("SHA-256").digest(b)); }
    static String random() { byte[] b=new byte[32]; new SecureRandom().nextBytes(b); return hex(b); }
    private static byte[] date(long t) throws Exception {
        java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyyMMddHHmmss'Z'",Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC")); return der(24,f.format(new Date(t)).getBytes("US-ASCII"));
    }
    private static X509Certificate certificate(KeyPair kp) throws Exception {
        byte[] alg=hexBytes("300d06092a864886f70d01010b0500");
        byte[] name=new X500Principal("CN=WPTV Local").getEncoded();
        long now=System.currentTimeMillis();
        byte[] tbs=der(48,join(der(160,der(2,new byte[]{2})),
            der(2,new BigInteger(128,new SecureRandom()).add(BigInteger.ONE).toByteArray()),
            alg,name,der(48,join(date(now-86400000L),date(now+10L*365*86400000L))),name,kp.getPublic().getEncoded()));
        Signature sig=Signature.getInstance("SHA256withRSA"); sig.initSign(kp.getPrivate()); sig.update(tbs);
        byte[] cert=der(48,join(tbs,alg,der(3,join(new byte[]{0},sig.sign()))));
        return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(cert));
    }
    static KeyStore identity(Context c) throws Exception {
        File f=new File(c.getFilesDir(),"local-tls.p12");
        char[] pass="WPTV-local-identity".toCharArray();
        KeyStore ks=KeyStore.getInstance("PKCS12");
        if(f.isFile()) { try(InputStream in=new FileInputStream(f)) { ks.load(in,pass); } return ks; }
        ks.load(null,pass);
        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA"); gen.initialize(2048);
        KeyPair kp=gen.generateKeyPair(); X509Certificate cert=certificate(kp);
        ks.setKeyEntry("local",kp.getPrivate(),pass,new java.security.cert.Certificate[]{cert});
        File tmp=new File(c.getFilesDir(),"local-tls.tmp");
        try(OutputStream out=new FileOutputStream(tmp)) { ks.store(out,pass); }
        if(!tmp.renameTo(f)) throw new IOException("TLS identity");
        return ks;
    }
    static SSLContext server(KeyStore ks) throws Exception {
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(ks,"WPTV-local-identity".toCharArray());
        SSLContext ssl=SSLContext.getInstance("TLS"); ssl.init(km.getKeyManagers(),null,new SecureRandom()); return ssl;
    }
    static String fingerprint(KeyStore ks) throws Exception { return hash(ks.getCertificate("local").getEncoded()); }
    // A null pin is used ONLY to display the certificate fingerprint before manual verification.
    private static String cachedPin;
    private static SSLContext cachedClient;
    static synchronized SSLContext client(final String pin) throws Exception {
        if(pin!=null && pin.equals(cachedPin) && cachedClient!=null) return cachedClient;
        SSLContext ssl=createClient(pin);
        if(pin!=null) {cachedPin=pin;cachedClient=ssl;}
        return ssl;
    }
    private static SSLContext createClient(final String pin) throws Exception {
        X509TrustManager tm=new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] c,String a) throws CertificateException { throw new CertificateException(); }
            public void checkServerTrusted(X509Certificate[] c,String a) throws CertificateException {
                if(c==null || c.length==0) throw new CertificateException();
                if(pin!=null) try {
                    if(!MessageDigest.isEqual(hash(c[0].getEncoded()).getBytes("US-ASCII"),pin.getBytes("US-ASCII")))
                        throw new CertificateException("Certificate changed");
                } catch(GeneralSecurityException | UnsupportedEncodingException e) { throw new CertificateException(e); }
            }
        };
        SSLContext ssl=SSLContext.getInstance("TLS"); ssl.init(null,new TrustManager[]{tm},new SecureRandom()); return ssl;
    }
    static HttpsURLConnection connection(String url,String pin) throws Exception {
        if(pin==null || !pin.matches("[0-9a-f]{64}")) throw new IOException("Missing TV fingerprint");
        HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection(Proxy.NO_PROXY);
        c.setSSLSocketFactory(client(pin).getSocketFactory());
        c.setHostnameVerifier((host,session)->true); // Certificate is pinned to the QR / manually compared fingerprint.
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(10000); c.setReadTimeout(60000); return c;
    }
    static String inspect(String host) throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)new URL("https://"+host+"/hello").openConnection(Proxy.NO_PROXY);
        c.setSSLSocketFactory(client(null).getSocketFactory()); c.setHostnameVerifier((h,s)->true);
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(2000); c.setReadTimeout(2000);
        try { c.connect(); return hash(c.getServerCertificates()[0].getEncoded()); } finally { c.disconnect(); }
    }
}
