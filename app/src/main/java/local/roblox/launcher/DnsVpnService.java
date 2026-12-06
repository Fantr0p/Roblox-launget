package local.roblox.launcher;

import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Local VPN that captures ONLY DNS traffic (route 10.77.0.2/32). Names under the Roblox domains are
 * answered with the lobby PC's address; every other name is forwarded to a public DNS server through a
 * protected socket, so normal internet access keeps working. No root needed.
 */
public class DnsVpnService extends VpnService {
    public static volatile boolean running = false;
    static final String[] DOMAINS = {"roblox.com", "robloxlabs.com", "rbxcdn.com"};
    private static final String DNS_ADDR = "10.77.0.2";
    private static final byte[] UPSTREAM = {8, 8, 8, 8};

    private ParcelFileDescriptor tun;
    private Thread worker;
    private volatile boolean stop;
    private ExecutorService pool;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        String ip = intent == null ? null : intent.getStringExtra("ip");
        byte[] addr = parseIp(ip);
        if (addr == null) {
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        shutdown();
        try {
            Builder b = new Builder();
            b.setSession("Local Roblox DNS");
            b.addAddress("10.77.0.1", 32);
            b.addDnsServer(DNS_ADDR);
            b.addRoute(DNS_ADDR, 32);
            tun = b.establish();
        } catch (RuntimeException e) {
            tun = null;
        }
        if (tun == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        stop = false;
        pool = Executors.newFixedThreadPool(4);
        final byte[] answerIp = addr;
        worker = new Thread(new Runnable() {
            public void run() { loop(answerIp); }
        }, "dns-vpn");
        worker.start();
        running = true;
        return START_NOT_STICKY;
    }

    private static byte[] parseIp(String s) {
        if (s == null) return null;
        String[] p = s.trim().split("\\.");
        if (p.length != 4) return null;
        byte[] r = new byte[4];
        try {
            for (int i = 0; i < 4; i++) {
                int v = Integer.parseInt(p[i]);
                if (v < 0 || v > 255) return null;
                r[i] = (byte) v;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return r;
    }

    private void loop(byte[] answerIp) {
        final FileInputStream in = new FileInputStream(tun.getFileDescriptor());
        final FileOutputStream out = new FileOutputStream(tun.getFileDescriptor());
        byte[] buf = new byte[32767];
        try {
            while (!stop) {
                int n = in.read(buf);
                if (n < 0) break;
                if (n == 0) { Thread.sleep(20); continue; }
                final DnsPacket.Query q = DnsPacket.parse(buf, n);
                if (q == null) continue;
                if (DnsPacket.matches(q.name, DOMAINS)) {
                    byte[] resp = DnsPacket.answer(q.dns, q.qEnd, q.qtype == 1 ? answerIp : null);
                    write(out, DnsPacket.wrap(q, resp));
                } else {
                    final FileOutputStream fo = out;
                    pool.execute(new Runnable() {
                        public void run() { forward(q, fo); }
                    });
                }
            }
        } catch (IOException e) {
            // tunnel closed
        } catch (InterruptedException e) {
            // stopping
        } finally {
            running = false;
        }
    }

    private void forward(DnsPacket.Query q, FileOutputStream out) {
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            protect(s); // keep this socket OUTSIDE the VPN, otherwise it would loop back into the tunnel
            s.setSoTimeout(3000);
            s.send(new DatagramPacket(q.dns, q.dns.length, InetAddress.getByAddress(UPSTREAM), 53));
            byte[] rb = new byte[1500];
            DatagramPacket rp = new DatagramPacket(rb, rb.length);
            s.receive(rp);
            byte[] data = new byte[rp.getLength()];
            System.arraycopy(rb, 0, data, 0, data.length);
            write(out, DnsPacket.wrap(q, data));
        } catch (IOException e) {
            // timeout or no network: the client will retry
        } finally {
            if (s != null) s.close();
        }
    }

    private static void write(FileOutputStream out, byte[] packet) throws IOException {
        synchronized (out) { out.write(packet); }
    }

    private void shutdown() {
        stop = true;
        running = false;
        if (pool != null) { pool.shutdownNow(); pool = null; }
        if (tun != null) {
            try { tun.close(); } catch (IOException ignored) { }
            tun = null;
        }
        if (worker != null) { worker.interrupt(); worker = null; }
    }

    @Override
    public void onRevoke() {
        shutdown();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        shutdown();
    }
}
