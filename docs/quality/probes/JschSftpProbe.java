import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.UserInfo;
import java.io.InputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

/** Isolated fixture only. No production dependency, password, shell, mutation,
 * automatic trust, or external endpoint. Uses a generated disposable identity. */
public final class JschSftpProbe {
    private static final String HOST = "127.0.0.1";
    private static final int IO_MS = 5000;
    private static final int MAX_ENTRIES = 32;
    private static final int MAX_BYTES = 65536;
    private static final byte[] EXPECTED = "FILERION-SFTP-FIXTURE\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Pin implements HostKeyRepository {
        private final String expectedHost;
        private final byte[] digest;
        private boolean matched;
        private boolean rejected;
        Pin(int port, byte[] digest) {
            this.expectedHost = "[" + HOST + "]:" + port;
            this.digest = digest.clone();
        }
        public int check(String host, byte[] key) {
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
        public void add(HostKey key, UserInfo info) { throw new SecurityException("Trust mutation denied"); }
        public void remove(String host, String type) { throw new SecurityException("Trust mutation denied"); }
        public void remove(String host, String type, byte[] key) { throw new SecurityException("Trust mutation denied"); }
        public String getKnownHostsRepositoryID() { return "isolated-pin"; }
        public HostKey[] getHostKey() { return new HostKey[0]; }
        public HostKey[] getHostKey(String host, String type) { return new HostKey[0]; }
    }

    private static Session prepare(JSch jsch, String user, int port, Pin pin) throws JSchException {
        Session session = jsch.getSession(user,HOST,port);
        session.setHostKeyRepository(pin);
        session.setConfig("StrictHostKeyChecking","yes");
        session.setConfig("enable_strict_kex","yes");
        session.setConfig("require_strict_kex","yes");
        session.setConfig("host_certificate_to_key_fallback","no");
        session.setConfig("server_host_key","ecdsa-sha2-nistp256");
        session.setConfig("kex","ecdh-sha2-nistp256");
        session.setConfig("cipher.c2s","aes128-gcm@openssh.com");
        session.setConfig("cipher.s2c","aes128-gcm@openssh.com");
        session.setConfig("mac.c2s","hmac-sha2-256-etm@openssh.com");
        session.setConfig("mac.s2c","hmac-sha2-256-etm@openssh.com");
        session.setConfig("compression.c2s","none");
        session.setConfig("compression.s2c","none");
        session.setConfig("PreferredAuthentications","publickey");
        session.setConfig("PubkeyAcceptedAlgorithms","ecdsa-sha2-nistp256");
        session.setConfig("MaxAuthTries","1");
        session.setConfig("ClearAllForwardings","yes");
        session.setTimeout(IO_MS);
        return session;
    }

    private static void wrongPin(JSch client, String user, int port, byte[] digest) throws Exception {
        byte[] changed = digest.clone();
        changed[0] ^= 1;
        Pin pin = new Pin(port,changed);
        Session session = prepare(client,user,port,pin);
        try {
            session.connect(IO_MS);
            throw new AssertionError("Wrong pin accepted");
        } catch (JSchException expected) {
            require(pin.rejected && !pin.matched,"Failure was not an actual host-key denial");
            require(!session.isConnected(),"Wrong pin left session connected");
        } finally { session.disconnect(); }
        System.out.println("SFTP_FIXTURE wrong_host_key rejected");
    }

    private static void readOnly(JSch client, String user, int port, byte[] digest, String root) throws Exception {
        Pin pin = new Pin(port,digest);
        Session session = prepare(client,user,port,pin);
        ChannelSftp sftp = null;
        try {
            session.connect(IO_MS);
            require(pin.matched && !pin.rejected && session.isStrictKex(),"Unqualified SSH negotiation");
            sftp = (ChannelSftp)session.openChannel("sftp");
            sftp.connect(IO_MS);
            sftp.setBulkRequests(1);
            require(sftp.lstat(root).isDir() && root.equals(sftp.realpath(root)),"Fixture root changed");
            Set<String> names = new HashSet<>();
            int[] observed = {0};
            boolean[] invalid = {false};
            sftp.ls(root, entry -> {
                if (++observed[0] > MAX_ENTRIES) {
                    invalid[0] = true;
                    return ChannelSftp.LsEntrySelector.BREAK;
                }
                String name = entry.getFilename();
                if (name.equals(".") || name.equals("..")) return ChannelSftp.LsEntrySelector.CONTINUE;
                if (entry.getAttrs().isLink()) return ChannelSftp.LsEntrySelector.CONTINUE;
                if (!name.matches("[A-Za-z0-9_.-]{1,80}") || !names.add(name)) {
                    invalid[0] = true;
                    return ChannelSftp.LsEntrySelector.BREAK;
                }
                return ChannelSftp.LsEntrySelector.CONTINUE;
            });
            require(!invalid[0] && names.equals(Set.of("payload.txt")),"Bounded listing or link filtering failed");
            String path = root+"/payload.txt";
            SftpATTRS before = sftp.lstat(path);
            require(before.isReg() && !before.isLink() && before.getSize() == EXPECTED.length &&
                path.equals(sftp.realpath(path)),"Unexpected file identity");
            byte[] data;
            try (InputStream in = sftp.get(path)) {
                data = in.readNBytes(MAX_BYTES+1);
            }
            SftpATTRS after = sftp.lstat(path);
            require(data.length <= MAX_BYTES && Arrays.equals(data,EXPECTED) &&
                after.isReg() && !after.isLink() && before.getSize()==after.getSize() &&
                before.getMTime()==after.getMTime() && path.equals(sftp.realpath(path)),
                "Readback or observed attributes differ");
            require(sftp.lstat(root+"/link.txt").isLink(),"Link fixture missing");
            System.out.println("SFTP_FIXTURE strict_kex_pinned_read_only passed");
        } finally {
            if (sftp != null) sftp.disconnect();
            session.disconnect();
        }
    }

    public static void main(String[] args) throws Exception {
        require(args.length==5,"Fixture argument count");
        String user=args[0], root=args[3];
        int port=Integer.parseInt(args[1]);
        require(port>=1024 && port<=65535 && root.startsWith("/tmp/filerion-sftp-") &&
            root.matches("/[A-Za-z0-9_./-]+"),"Fixture boundary");
        byte[] digest=Base64.getDecoder().decode(args[2]);
        require(digest.length==32,"Invalid fixture fingerprint");
        JSch client=new JSch();
        try {
            client.addIdentity(args[4]);
            wrongPin(client,user,port,digest);
            readOnly(client,user,port,digest,root);
        } finally { client.removeAllIdentity(); }
        System.out.println("SFTP_FIXTURE_RESULT 2/2");
    }
}
