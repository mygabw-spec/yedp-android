package bw.gov.yedp;

import android.content.Context;

import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

/** Finds the YEDP server on the network the phone is connected to. */
final class Finder {
    interface Progress { void say(String text); }

    /** The server's gateway answers this text at  /YEDF/_check  (see gate.php). */
    private static final String MARK = "YEDF gateway OK";

    private Finder() {}

    static boolean probe(Context c, String base, String path) {
        HttpsURLConnection h = null;
        try {
            h = Pins.open(c, base + path + "_check", 700, 1500);
            if (h.getResponseCode() != 200) return false;
            InputStream in = h.getInputStream();
            byte[] buf = new byte[200];
            int total = 0, n;
            while (total < buf.length && (n = in.read(buf, total, buf.length - total)) > 0) total += n;
            return new String(buf, 0, total, "UTF-8").contains(MARK);
        } catch (Exception e) {
            return false;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    /** Wi-Fi and hotspot networks of this phone, as "192.168.0." prefixes (mobile data and VPNs are skipped). */
    static List<String> subnets() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName();
                if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("tun") || n.startsWith("v4-") || n.startsWith("dummy")) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    byte[] b = a.getAddress();
                    String p = (b[0] & 255) + "." + (b[1] & 255) + "." + (b[2] & 255) + ".";
                    if (!out.contains(p)) out.add(p);
                }
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Tries the saved address first, then searches every address on the phone's own network. */
    static String find(final Context c, String savedBase, final String path, boolean scan, Progress p) {
        if (savedBase != null) {
            p.say("Checking the saved server…");
            if (probe(c, savedBase, path)) return savedBase;
        }
        if (!scan) return null;
        List<String> nets = subnets();
        if (nets.isEmpty()) { p.say("No Wi-Fi network found. Connect to the same Wi-Fi as the server."); return null; }
        for (String pre : nets) {
            p.say("Searching your network (" + pre + "x)…");
            String hit = scanSubnet(c, pre, path, savedBase);
            if (hit != null) return hit;
        }
        return null;
    }

    private static String scanSubnet(final Context c, String prefix, final String path, String skipBase) {
        ExecutorService ex = Executors.newFixedThreadPool(48);
        CompletionService<String> cs = new ExecutorCompletionService<>(ex);
        int count = 0;
        for (int i = 1; i < 255; i++) {
            final String base = "https://" + prefix + i;
            if (base.equals(skipBase)) continue;
            count++;
            cs.submit(() -> probe(c, base, path) ? base : null);
        }
        String hit = null;
        try {
            for (int k = 0; k < count && hit == null; k++) hit = cs.take().get();
        } catch (Exception ignored) { }
        ex.shutdownNow();
        return hit;
    }
}
