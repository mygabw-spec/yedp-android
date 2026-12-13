package bw.gov.yedp;

import android.content.Context;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Certificate pinning for the YEDP server.
 *
 * The server certificate is made for one IP address, but the server's IP changes with every network.
 * So the app does not rely on the IP written inside the certificate. Instead it recognises YOUR server
 * by the fingerprint of its public key (listed in assets/server_pins.txt). A certificate is accepted when
 *   - its key fingerprint is in that list, and it has not expired, OR
 *   - it is a normal certificate that Android trusts (for example a Let's Encrypt domain later).
 * Anyone else's certificate is refused.
 */
final class Pins {
    private static Set<String> pins;
    private static SSLSocketFactory factory;
    private static X509TrustManager system;

    private Pins() {}

    static synchronized Set<String> load(Context c) {
        if (pins != null) return pins;
        Set<String> s = new HashSet<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("server_pins.txt")))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("sha256/")) s.add(line.substring(7).trim());
            }
        } catch (IOException ignored) { }
        pins = s;
        return s;
    }

    static String spki(X509Certificate cert) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(cert.getPublicKey().getEncoded());
        return Base64.encodeToString(d, Base64.NO_WRAP);
    }

    static boolean matches(Context c, X509Certificate cert) {
        try {
            if (cert == null) return false;
            if (new Date().after(cert.getNotAfter())) return false;
            return load(c).contains(spki(cert));
        } catch (Exception e) {
            return false;
        }
    }

    private static synchronized SSLSocketFactory factory(final Context c) throws Exception {
        if (factory != null) return factory;
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init((KeyStore) null);
        for (TrustManager t : tmf.getTrustManagers()) if (t instanceof X509TrustManager) system = (X509TrustManager) t;
        final Context app = c.getApplicationContext();
        X509TrustManager tm = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
                system.checkClientTrusted(chain, type);
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                if (chain != null && chain.length > 0 && matches(app, chain[0])) return;
                system.checkServerTrusted(chain, type);
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return system.getAcceptedIssuers(); }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{tm}, null);
        factory = ctx.getSocketFactory();
        return factory;
    }

    /** An HTTPS connection that accepts the pinned YEDP certificate whatever IP it is reached on. */
    static HttpsURLConnection open(final Context c, String url, int connectMs, int readMs) throws Exception {
        final Context app = c.getApplicationContext();
        HttpsURLConnection h = (HttpsURLConnection) new URL(url).openConnection();
        h.setSSLSocketFactory(factory(c));
        h.setHostnameVerifier((host, session) -> {
            try {
                java.security.cert.Certificate[] pc = session.getPeerCertificates();
                if (pc.length > 0 && pc[0] instanceof X509Certificate && matches(app, (X509Certificate) pc[0])) return true;
            } catch (Exception ignored) { }
            return HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session);
        });
        h.setConnectTimeout(connectMs);
        h.setReadTimeout(readMs);
        h.setInstanceFollowRedirects(false);
        h.setUseCaches(false);
        return h;
    }
}
