import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.SocketFactory;
import com.jcraft.jsch.UserInfo;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Isolated candidate carrier for the read-only SFTP contract.
 * Deliberately outside app sources until exact JVM and Android qualification.
 * A caller supplies an explicitly resolved address and fresh owned JSch
 * identity inventory. No DNS, ambient config, password, shell or mutation API.
 * The outer fixture process also has a hard timeout; provider thread cleanup
 * and Android runtime have not yet been qualified.
 */
final class JschReadChannelCandidate implements AutoCloseable {
    private static final int IO_MS = 5000;
    private static final long DEADLINE_NS = 30_000_000_000L;
    private static final int MAX_ENTRIES = 512;
    private static final long MAX_BYTES = 32L * 1024 * 1024;

    static final class Pin implements HostKeyRepository {
        private final String expectedHost;
        private final byte[] digest;
        private boolean matched;
        private boolean rejected;

        Pin(String host, int port, byte[] digest) {
            if (digest.length != 32) throw new IllegalArgumentException("Invalid pin");
            expectedHost = port == 22 ? host : "[" + host + "]:" + port;
            this.digest = digest.clone();
        }
        public synchronized int check(String host, byte[] key) {
            boolean ok = false;
            try {
                ok = expectedHost.equals(host) && key != null && key.length >= 8 &&
                    key.length <= 8192 && MessageDigest.isEqual(digest,
                        MessageDigest.getInstance("SHA-256").digest(key));
            } catch (Exception ignored) {}
            if (!ok) rejected = true;
            if (ok && !rejected) matched = true;
            return ok && !rejected ? OK : CHANGED;
        }
        synchronized boolean matched() { return matched && !rejected; }
        synchronized boolean rejected() { return rejected; }
        public void add(HostKey key, UserInfo info) { throw new SecurityException("Trust mutation denied"); }
        public void remove(String host, String type) { throw new SecurityException("Trust mutation denied"); }
        public void remove(String host, String type, byte[] key) { throw new SecurityException("Trust mutation denied"); }
        public String getKnownHostsRepositoryID() { return "isolated-pin"; }
        public HostKey[] getHostKey() { return new HostKey[0]; }
        public HostKey[] getHostKey(String host, String type) { return new HostKey[0]; }
    }

    @FunctionalInterface interface Visitor {
        void entry(String name, SftpATTRS attributes) throws IOException;
    }

    private final Socket socket = new Socket(java.net.Proxy.NO_PROXY);
    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean socketClaimed = new AtomicBoolean(false);
    private final Thread owner = Thread.currentThread();
    private final long started = System.nanoTime();
    private final BooleanSupplier cancelled;
    private final Timer watchdog = new Timer("filerion-sftp-candidate-deadline",true);
    private Session session;
    private ChannelSftp channel;
    private boolean reading;

    private JschReadChannelCandidate(BooleanSupplier cancelled) {
        this.cancelled = cancelled;
        watchdog.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                if (shouldStop()) abort();
            }
        },0,50);
    }
    private boolean shouldStop() {
        if (closed.get() || stopped.get() || owner.isInterrupted() ||
            System.nanoTime()-started >= DEADLINE_NS) return true;
        try { return cancelled.getAsBoolean(); }
        catch (RuntimeException failure) { return true; }
    }
    private void abort() {
        stopped.set(true);
        try { socket.close(); } catch (IOException ignored) {}
    }
    private void check() throws IOException {
        if (Thread.currentThread()!=owner) throw new IOException("SFTP candidate owner mismatch");
        if (shouldStop()) { abort(); throw new IOException("SFTP candidate stopped"); }
    }
    private void command() throws IOException {
        check();
        if (reading || channel==null || !channel.isConnected())
            throw new IOException("SFTP candidate unavailable");
    }

    static JschReadChannelCandidate open(JSch client, String user, String host, InetAddress resolved,
                                         int port, Pin pin, BooleanSupplier cancelled) throws IOException {
        // This first carrier is deliberately localhost-only; expansion to a
        // product endpoint requires an admitted resolver and credential owner.
        if (!"127.0.0.1".equals(host) || !host.equals(resolved.getHostAddress()) ||
            port<1024 || port>65535 || !user.matches("[A-Za-z_][A-Za-z0-9_.-]{0,63}"))
            throw new IOException("SFTP fixture endpoint rejected");
        return openApproved(client,user,host,resolved,port,pin,cancelled);
    }

    /** Explicit private IPv4 route only; no DNS or public endpoint. */
    static boolean lanEndpoint(String host, InetAddress address, int port) {
        byte[] bytes=address.getAddress();
        if (bytes.length!=4 || !host.equals(address.getHostAddress()) || port<1 || port>65535)
            return false;
        int a=bytes[0]&255, b=bytes[1]&255;
        return a==10 || (a==172 && b>=16 && b<=31) ||
            (a==192 && b==168) || (a==169 && b==254);
    }

    static JschReadChannelCandidate openLan(JSch client, String user, String host, InetAddress resolved,
                                            int port, Pin pin, BooleanSupplier cancelled) throws IOException {
        if (!lanEndpoint(host,resolved,port) || !user.matches("[A-Za-z0-9_.@-]{1,128}"))
            throw new IOException("SFTP LAN endpoint rejected");
        return openApproved(client,user,host,resolved,port,pin,cancelled);
    }

    private static JschReadChannelCandidate openApproved(JSch client, String user, String host,
                                         InetAddress resolved, int port, Pin pin,
                                         BooleanSupplier cancelled) throws IOException {
        JschReadChannelCandidate result = new JschReadChannelCandidate(cancelled);
        try {
            result.check();
            Session s = client.getSession(user,host,port);
            result.session = s;
            s.setHostKeyRepository(pin);
            s.setConfig("StrictHostKeyChecking","yes");
            s.setConfig("enable_strict_kex","yes");
            s.setConfig("require_strict_kex","yes");
            s.setConfig("host_certificate_to_key_fallback","no");
            s.setConfig("server_host_key","ecdsa-sha2-nistp256");
            s.setConfig("kex","ecdh-sha2-nistp256");
            s.setConfig("cipher.c2s","aes128-gcm@openssh.com");
            s.setConfig("cipher.s2c","aes128-gcm@openssh.com");
            s.setConfig("mac.c2s","hmac-sha2-256-etm@openssh.com");
            s.setConfig("mac.s2c","hmac-sha2-256-etm@openssh.com");
            s.setConfig("compression.c2s","none");
            s.setConfig("compression.s2c","none");
            // Do not send a preliminary none-auth request; only the explicitly
            // selected public-key method is permitted.
            s.setConfig("enable_auth_none","no");
            s.setConfig("PreferredAuthentications","publickey");
            s.setConfig("PubkeyAcceptedAlgorithms","ecdsa-sha2-nistp256");
            s.setConfig("MaxAuthTries","1");
            s.setConfig("ClearAllForwardings","yes");
            s.setTimeout(IO_MS);
            s.setSocketFactory(new SocketFactory() {
                public Socket createSocket(String requestedHost,int requestedPort) throws IOException {
                    result.check();
                    if (!host.equals(requestedHost) || port!=requestedPort ||
                        !result.socketClaimed.compareAndSet(false,true))
                        throw new IOException("SFTP socket scope rejected");
                    result.socket.connect(new InetSocketAddress(resolved,port),IO_MS);
                    result.socket.setSoTimeout(IO_MS);
                    result.check();
                    return result.socket;
                }
                public InputStream getInputStream(Socket socket) throws IOException {
                    if (socket!=result.socket) throw new IOException("SFTP socket mismatch");
                    return socket.getInputStream();
                }
                public OutputStream getOutputStream(Socket socket) throws IOException {
                    if (socket!=result.socket) throw new IOException("SFTP socket mismatch");
                    return socket.getOutputStream();
                }
            });
            s.connect(IO_MS);
            result.check();
            if (!pin.matched() || !s.isStrictKex()) throw new IOException("SSH negotiation rejected");
            result.channel = (ChannelSftp)s.openChannel("sftp");
            result.channel.connect(IO_MS);
            result.channel.setBulkRequests(1);
            result.check();
            return result;
        } catch (Exception failure) {
            result.close();
            throw new IOException("SFTP candidate connection rejected");
        }
    }

    // JSch's lstat/get/ls paths can use glob and escape processing. Never
    // forward an ambiguous path to those APIs, even if a caller omitted checks.
    private static void literal(String path) throws IOException {
        if (path==null || !path.startsWith("/") || path.length()>8192 ||
            path.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>8192 ||
            path.indexOf('*')>=0 || path.indexOf('?')>=0 || path.indexOf('\\')>=0 ||
            path.chars().anyMatch(Character::isISOControl))
            throw new IOException("Nonliteral SFTP path");
        if ("/".equals(path)) return;
        String[] parts=path.substring(1).split("/",-1);
        if (parts.length>32) throw new IOException("SFTP path depth");
        for (String part:parts)
            if (part.isEmpty() || part.equals(".") || part.equals(".."))
                throw new IOException("Nonliteral SFTP component");
    }
    SftpATTRS lstat(String path) throws IOException {
        command(); literal(path);
        try {
            SftpATTRS attrs=channel.lstat(path);
            check();
            return attrs;
        } catch (Exception failure) { throw new IOException("SFTP lstat rejected"); }
    }
    String realpath(String path) throws IOException {
        command(); literal(path);
        try {
            String resolved=channel.realpath(path);
            check(); literal(resolved);
            return resolved;
        } catch (Exception failure) { throw new IOException("SFTP realpath rejected"); }
    }
    void list(String path, Visitor visitor) throws IOException {
        command(); literal(path);
        int[] count={0};
        IOException[] denied={null};
        try {
            channel.ls(path,entry -> {
                try {
                    check();
                    if (++count[0]>MAX_ENTRIES) throw new IOException("SFTP listing exceeds bound");
                    visitor.entry(entry.getFilename(),entry.getAttrs());
                    return ChannelSftp.LsEntrySelector.CONTINUE;
                } catch (Exception failure) {
                    denied[0]=new IOException("SFTP listing rejected");
                    return ChannelSftp.LsEntrySelector.BREAK;
                }
            });
            if (denied[0]!=null) throw denied[0];
            check();
        } catch (Exception failure) { throw new IOException("SFTP listing rejected"); }
    }
    InputStream openRead(String path) throws IOException {
        command(); literal(path);
        try {
            InputStream stream=channel.get(path);
            reading=true;
            return new FilterInputStream(stream) {
                private long total;
                private boolean released;
                @Override public int read() throws IOException {
                    byte[] one=new byte[1];
                    int n=read(one,0,1);
                    return n==-1 ? -1 : one[0]&255;
                }
                @Override public int read(byte[] buffer,int offset,int length) throws IOException {
                    check();
                    if (released) throw new IOException("SFTP stream closed");
                    java.util.Objects.checkFromIndexSize(offset,length,buffer.length);
                    if (length==0) return 0;
                    int request=(int)Math.min(length,MAX_BYTES-total+1);
                    int n=super.read(buffer,offset,request);
                    check();
                    if (n==0 || n>request || n < -1 || n>MAX_BYTES-total) {
                        abort(); throw new IOException("SFTP stream bound");
                    }
                    if (n>0) total+=n;
                    return n;
                }
                @Override public long skip(long n) throws IOException {
                    throw new IOException("SFTP stream skip disabled");
                }
                @Override public boolean markSupported() { return false; }
                @Override public synchronized void mark(int limit) {}
                @Override public synchronized void reset() throws IOException {
                    throw new IOException("SFTP stream reset disabled");
                }
                @Override public void close() throws IOException {
                    if (released) return;
                    released=true;
                    try { super.close(); check(); }
                    finally { reading=false; }
                }
            };
        } catch (Exception failure) { throw new IOException("SFTP read rejected"); }
    }
    @Override public void close() throws IOException {
        if (!closed.compareAndSet(false,true)) return;
        watchdog.cancel();
        // Raw close first also wakes a blocked provider reader. The fixture
        // process timeout remains the ultimate containment for library cleanup.
        abort();
        if (channel!=null) channel.disconnect();
        if (session!=null) session.disconnect();
        if (!socket.isClosed()) throw new IOException("SFTP socket closure unconfirmed");
    }
}
