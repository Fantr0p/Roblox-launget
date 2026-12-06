package local.roblox.launcher;

/** Pure-Java IPv4/UDP/DNS helpers (no Android dependencies, unit-testable on a PC). */
public final class DnsPacket {
    private DnsPacket() {}

    public static final class Query {
        public final byte[] srcIp = new byte[4];
        public final byte[] dstIp = new byte[4];
        public int srcPort;
        public int dstPort;
        public byte[] dns;
        public String name;
        public int qtype;
        public int qEnd; // end of the question section inside dns[]
    }

    private static int u16(byte[] b, int o) {
        return ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF);
    }

    /** Returns a parsed DNS query inside an IPv4/UDP packet to port 53, or null if the packet is anything else. */
    public static Query parse(byte[] b, int len) {
        if (len < 20 + 8 + 12) return null;
        if (((b[0] >> 4) & 0xF) != 4) return null;
        int ihl = (b[0] & 0xF) * 4;
        if (ihl < 20 || len < ihl + 8 + 12) return null;
        if ((b[9] & 0xFF) != 17) return null;
        int total = Math.min(u16(b, 2), len);
        Query q = new Query();
        System.arraycopy(b, 12, q.srcIp, 0, 4);
        System.arraycopy(b, 16, q.dstIp, 0, 4);
        q.srcPort = u16(b, ihl);
        q.dstPort = u16(b, ihl + 2);
        if (q.dstPort != 53) return null;
        int dnsLen = Math.min(u16(b, ihl + 4) - 8, total - ihl - 8);
        if (dnsLen < 12) return null;
        q.dns = new byte[dnsLen];
        System.arraycopy(b, ihl + 8, q.dns, 0, dnsLen);
        if ((u16(q.dns, 2) & 0x8000) != 0) return null; // already a response
        if (u16(q.dns, 4) != 1) return null;             // exactly one question
        StringBuilder sb = new StringBuilder();
        int i = 12;
        while (true) {
            if (i >= dnsLen) return null;
            int n = q.dns[i] & 0xFF;
            if (n == 0) { i++; break; }
            if ((n & 0xC0) != 0 || i + 1 + n > dnsLen) return null;
            if (sb.length() > 0) sb.append('.');
            for (int k = 0; k < n; k++) sb.append((char) (q.dns[i + 1 + k] & 0xFF));
            i += n + 1;
        }
        if (i + 4 > dnsLen) return null;
        q.name = sb.toString().toLowerCase(java.util.Locale.US);
        q.qtype = u16(q.dns, i);
        q.qEnd = i + 4;
        return q;
    }

    public static boolean matches(String name, String[] domains) {
        for (String d : domains) {
            if (name.equals(d) || name.endsWith("." + d)) return true;
        }
        return false;
    }

    /** Builds a DNS response: one A record (ip != null) or an empty NOERROR answer (ip == null). */
    public static byte[] answer(byte[] dns, int qEnd, byte[] ip) {
        int extra = ip == null ? 0 : 16;
        byte[] out = new byte[qEnd + extra];
        out[0] = dns[0];
        out[1] = dns[1];
        out[2] = (byte) 0x81;
        out[3] = (byte) 0x80;
        out[5] = 1;                    // QDCOUNT = 1
        out[7] = (byte) (ip == null ? 0 : 1); // ANCOUNT
        System.arraycopy(dns, 12, out, 12, qEnd - 12);
        if (ip != null) {
            int p = qEnd;
            out[p++] = (byte) 0xC0; out[p++] = 0x0C; // name pointer
            out[p++] = 0; out[p++] = 1;               // TYPE A
            out[p++] = 0; out[p++] = 1;               // CLASS IN
            out[p++] = 0; out[p++] = 0; out[p++] = 0; out[p++] = 60; // TTL
            out[p++] = 0; out[p++] = 4;               // RDLENGTH
            System.arraycopy(ip, 0, out, p, 4);
        }
        return out;
    }

    public static int checksum(byte[] b, int off, int len) {
        long sum = 0;
        for (int i = 0; i + 1 < len; i += 2) sum += u16(b, off + i);
        if ((len & 1) == 1) sum += (b[off + len - 1] & 0xFF) << 8;
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        return (int) (~sum & 0xFFFF);
    }

    /** Wraps a DNS payload into an IPv4/UDP reply addressed back to the original sender. */
    public static byte[] wrap(Query q, byte[] dnsPayload) {
        int total = 20 + 8 + dnsPayload.length;
        byte[] p = new byte[total];
        p[0] = 0x45;
        p[2] = (byte) (total >> 8); p[3] = (byte) total;
        p[6] = 0x40;                  // DF
        p[8] = 64;                    // TTL
        p[9] = 17;                    // UDP
        System.arraycopy(q.dstIp, 0, p, 12, 4);
        System.arraycopy(q.srcIp, 0, p, 16, 4);
        int cs = checksum(p, 0, 20);
        p[10] = (byte) (cs >> 8); p[11] = (byte) cs;
        p[20] = (byte) (q.dstPort >> 8); p[21] = (byte) q.dstPort;
        p[22] = (byte) (q.srcPort >> 8); p[23] = (byte) q.srcPort;
        int ul = 8 + dnsPayload.length;
        p[24] = (byte) (ul >> 8); p[25] = (byte) ul;
        // UDP checksum 0 = not used (valid for IPv4)
        System.arraycopy(dnsPayload, 0, p, 28, dnsPayload.length);
        return p;
    }
}
