import com.hierynomus.mssmb2.*;
import com.hierynomus.smb.SMBPacket;
import com.hierynomus.smb.SMBPacketData;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.connection.PacketEncryptor;
import javax.crypto.SecretKey;
import java.util.function.BooleanSupplier;
import com.hierynomus.smbj.transport.TransportLayerFactory;
import com.hierynomus.protocol.transport.*;
import java.io.*;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Isolated numeric private-IPv4 SMBJ transport candidate. Not an admitted provider.
 * Loopback fixture retained; LAN port 445 only, no DNS or proxy.
 * Bounds Direct TCP frames BEFORE allocation. Plaintext only for negotiation
 * and session setup; once sealed, exact-session encrypted transforms only.
 * Before forwarding sealed frames, independently inspect their authenticated
 * plaintext using the negotiated SMBJ AEAD implementation. The library still
 * performs its normal incoming validation. Scope also constrains tree and
 * serialized CREATE requests. Ancestor containment is not atomic.
 */
final class SmbEncryptedTransportCandidate
        implements TransportLayerFactory<SMBPacketData<?>,SMBPacket<?,?>> {
    private static final int MAX_FRAME=1024*1024, IO_MS=5000;
    private static final long DEADLINE_NANOS=30_000_000_000L;
    private final int port;
    private final SmbReadScopeCandidate scope;
    private final BooleanSupplier cancelled;
    interface SocketBinder { void bind(Socket socket) throws IOException; }
    private final SocketBinder binder;
    private final AtomicBoolean claimed=new AtomicBoolean();
    private final Gate gate=new Gate();
    private volatile Channel channel;

    SmbEncryptedTransportCandidate(int port) { this(port,()->false); }
    SmbEncryptedTransportCandidate(int port,BooleanSupplier cancelled) {
        this(port,cancelled,new SmbReadScopeCandidate("Documents",""));
    }
    SmbEncryptedTransportCandidate(int port,BooleanSupplier cancelled,SmbReadScopeCandidate scope) {
        this(port,cancelled,scope,null);
    }
    SmbEncryptedTransportCandidate(int port,BooleanSupplier cancelled,SmbReadScopeCandidate scope,SocketBinder binder) {
        if(scope==null || (port!=445 && (!scope.loopback() || port<1024)) || port>65535 ||
            (!scope.loopback() && binder==null))
            throw new IllegalArgumentException("SMB endpoint/binding");
        this.port=port;
        this.scope=java.util.Objects.requireNonNull(scope);
        this.cancelled=java.util.Objects.requireNonNull(cancelled);
        this.binder=binder;
    }

    SmbConfig config() {
        return SmbConfig.builder().withDialects(SMB2Dialect.SMB_3_1_1)
            // This password-only candidate uses the reviewed NTLMv2 path.
            // No Kerberos/GSS authenticator or automatic alternate mechanism.
            .withAuthenticators(new com.hierynomus.smbj.auth.NtlmAuthenticator.Factory())
            .withSigningEnabled(true).withSigningRequired(true).withEncryptData(true)
            .withDfsEnabled(false).withMultiProtocolNegotiate(false)
            .withBufferSize(65536).withTimeout(5,TimeUnit.SECONDS)
            .withSoTimeout(5,TimeUnit.SECONDS).withTransportLayerFactory(this).build();
    }

    @Override public TransportLayer<SMBPacket<?,?>> createTransportLayer(
            PacketHandlers<SMBPacketData<?>,SMBPacket<?,?>> handlers,SmbConfig config) {
        if(!claimed.compareAndSet(false,true)) throw new IllegalStateException("One transport only");
        Channel result=new Channel(handlers,config);
        channel=result;
        return result;
    }

    /** Call only after successful authenticate(), before any tree operation. */
    void seal(Session session) throws IOException {
        Channel owned=channel;
        if(owned==null) throw denied();
        try {
            owned.check();
            if(!owned.isConnected() || session==null ||
                session.getConnection()!=owned.handlers.getReceiver() ||
                !session.getConnection().isConnected() ||
                session.getConnection().getNegotiatedProtocol().getDialect()!=SMB2Dialect.SMB_3_1_1 ||
                session.isGuest() || session.isAnonymous() ||
                !owned.config.isSigningRequired() ||
                !session.getConnection().getConnectionContext().isServerRequiresSigning() ||
                // SMBJ disables separate session signing when the server
                // mandates session encryption (SMBSessionBuilder). Require
                // negotiated signing policy and authenticated encryption,
                // not a redundant per-message signature on AEAD ciphertext.
                !(session.isSigningRequired() || session.getSessionContext().isEncryptData()) ||
                !session.shouldEncryptData() || session.getSessionContext().getSessionKey()==null ||
                session.getSessionContext().getSigningKey()==null ||
                session.getSessionContext().getEncryptionKey()==null ||
                session.getSessionContext().getDecryptionKey()==null) throw denied();
            SMB3EncryptionCipher cipher=session.getConnection().getConnectionContext().getCipherId();
            if(cipher!=SMB3EncryptionCipher.AES_128_GCM && cipher!=SMB3EncryptionCipher.AES_128_CCM)
                throw denied();
            owned.crypto=new Crypto(owned.config,cipher,session.getSessionId(),
                session.getSessionContext().getEncryptionKey(),session.getSessionContext().getDecryptionKey(),scope);
            gate.seal(session.getSessionId());
            owned.check();
        } catch(Exception failure) { owned.abort(); throw denied(); }
    }

    /** Uses the exact negotiated library cipher/provider, not a new trust path.
     * Extra decryption in the isolated candidate is intentionally measured
     * separately from future production optimization.
     */
    static final class Crypto {
        private final SmbConfig config;
        private final SMB3EncryptionCipher cipher;
        private final long sessionId;
        private final SecretKey sending,receiving;
        private final SmbReadScopeCandidate scope;
        Crypto(SmbConfig config,SMB3EncryptionCipher cipher,long sessionId,SecretKey sending,SecretKey receiving,
               SmbReadScopeCandidate scope) {
            this.config=config; this.cipher=cipher; this.sessionId=sessionId;
            this.sending=sending; this.receiving=receiving; this.scope=java.util.Objects.requireNonNull(scope);
        }
        void verify(byte[] frame,boolean incoming) throws IOException {
            byte[] plaintext=null;
            try {
                PacketEncryptor decryptor=new PacketEncryptor(config.getSecurityProvider());
                decryptor.setCipher(cipher);
                plaintext=decryptor.decrypt(new SMB3EncryptedPacketData(frame),
                    incoming?receiving:sending);
                if(plaintext.length!=frame.length-52 ||
                    !Gate.validPlaintext(plaintext,sessionId,incoming)) throw denied();
                scope.verify(plaintext,incoming);
            } catch(Exception failure) { throw denied(); }
            finally { if(plaintext!=null) Arrays.fill(plaintext,(byte)0); }
        }
    }

    boolean sealedSession(Session session) {
        Channel owned=channel;
        return owned!=null && session!=null && owned.isConnected() && owned.crypto!=null &&
            session.getConnection()==owned.handlers.getReceiver() && gate.sealedFor(session.getSessionId());
    }
    void closeOwnedTransport() throws IOException {
        Channel owned=channel;
        if(owned!=null) owned.disconnect();
    }

    static final class Gate {
        private boolean sealed,failed;
        private long sessionId;
        synchronized void seal(long sessionId) throws IOException {
            if(failed || sealed || sessionId==0) { failed=true; throw denied(); }
            this.sessionId=sessionId; sealed=true;
        }
        synchronized void fail() { failed=true; }
        synchronized boolean failed() { return failed; }
        synchronized boolean sealedFor(long id) { return sealed && !failed && sessionId==id; }
        synchronized boolean check(byte[] frame,boolean incoming) throws IOException {
            if(failed || !valid(frame,incoming)) { failed=true; throw denied(); }
            return sealed;
        }
        static boolean validPlaintext(byte[] a,long session,boolean incoming) {
            if(a.length<64 || a.length>MAX_FRAME-52 || (a[0]&255)!=0xfe ||
                a[1]!='S' || a[2]!='M' || a[3]!='B' || u16(a,4)!=64 ||
                u32(a,20)!=0 || i64(a,40)!=session || ((u32(a,16)&1)!=0)!=incoming)
                return false;
            // No WRITE, SET_INFO, IOCTL, lock, notify, oplock or second setup.
            // CREATE access/disposition/options must still be constrained by
            // the future trusted read-only file adapter.
            switch(u16(a,12)) {
                case 2: case 3: case 4: case 5: case 6: case 8:
                case 12: case 13: case 14: case 16: return true;
                default: return false;
            }
        }
        private boolean valid(byte[] a,boolean incoming) {
            if(a.length>MAX_FRAME || a.length<64 || a[1]!='S' || a[2]!='M' || a[3]!='B') return false;
            if(sealed) {
                // The 52-byte transform header is followed by at least one
                // 64-byte SMB2 header; no raw SMB1/2 or compression frame.
                return (a[0]&255)==0xfd && a.length>=116 &&
                    u32(a,36)==a.length-52 && u16(a,40)==0 &&
                    u16(a,42)==1 && i64(a,44)==sessionId;
            }
            if((a[0]&255)!=0xfe || u16(a,4)!=64 || u32(a,20)!=0 ||
                ((u32(a,16)&1)!=0)!=incoming) return false;
            int command=u16(a,12);
            return command==0 || command==1;
        }
    }
    private static IOException denied() { return new IOException("SMB frame rejected"); }
    private static int u16(byte[] a,int i) { return (a[i]&255)|((a[i+1]&255)<<8); }
    private static long u32(byte[] a,int i) { return (long)u16(a,i)|((long)u16(a,i+2)<<16); }
    private static long i64(byte[] a,int i) { return u32(a,i)|(u32(a,i+4)<<32); }

    static byte[] readFrame(InputStream input) throws IOException {
        byte[] header=new byte[4];
        readExact(input,header);
        int n=((header[1]&255)<<16)|((header[2]&255)<<8)|(header[3]&255);
        if(header[0]!=0 || n<64 || n>MAX_FRAME) throw denied();
        byte[] frame=new byte[n];
        readExact(input,frame);
        return frame;
    }
    private static void readExact(InputStream input,byte[] bytes) throws IOException {
        int offset=0;
        while(offset<bytes.length) {
            int n=input.read(bytes,offset,bytes.length-offset);
            if(n<=0 || n>bytes.length-offset) throw denied();
            offset+=n;
        }
    }

    private final class Channel implements TransportLayer<SMBPacket<?,?>> {
        private final PacketHandlers<SMBPacketData<?>,SMBPacket<?,?>> handlers;
        private final Socket raw=new Socket(Proxy.NO_PROXY);
        private final AtomicBoolean started=new AtomicBoolean(),closed=new AtomicBoolean();
        private volatile Thread reader,watchdog,owner;
        private volatile long startedAt;
        private volatile Crypto crypto;
        private final SmbConfig config;
        Channel(PacketHandlers<SMBPacketData<?>,SMBPacket<?,?>> handlers,SmbConfig config) {
            this.handlers=handlers; this.config=config;
        }
        private boolean stopping() {
            if(closed.get() || (owner!=null && owner.isInterrupted()) ||
                System.nanoTime()-startedAt>=DEADLINE_NANOS) return true;
            try { return cancelled.getAsBoolean(); } catch(RuntimeException failure) { return true; }
        }
        void check() throws IOException {
            if(!started.get() || stopping()) { abort(); throw denied(); }
        }
        private void watch() {
            try {
                while(!stopping()) Thread.sleep(50);
                abort();
            } catch(InterruptedException ignored) { abort(); }
        }
        private void verify(byte[] frame,boolean incoming) throws IOException {
            check();
            if(gate.check(frame,incoming)) {
                Crypto current=crypto;
                if(current==null) throw denied();
                current.verify(frame,incoming);
            }
            check();
        }
        @Override public void connect(InetSocketAddress target) throws IOException {
            if(!started.compareAndSet(false,true) || closed.get() || !scope.matches(target,port)) {
                abort(); throw denied();
            }
            try {
                owner=Thread.currentThread(); startedAt=System.nanoTime();
                check();
                watchdog=new Thread(this::watch,"filerion-smb-candidate-watchdog");
                watchdog.setDaemon(true); watchdog.start();
                // Bind the still-unconnected raw socket to the exact approved
                // Android Network before any connect; no default-network fallback.
                if(binder!=null) binder.bind(raw);
                if(raw.isConnected() || raw.isClosed()) throw denied();
                check();
                raw.connect(new InetSocketAddress(scope.address(),port),IO_MS);
                raw.setSoTimeout(IO_MS); check();
                reader=new Thread(this::receive,"filerion-smb-candidate-reader");
                reader.setDaemon(true); reader.start();
            } catch(IOException | RuntimeException failure) { abort(); throw denied(); }
        }
        private void receive() {
            try {
                InputStream input=new BufferedInputStream(raw.getInputStream());
                while(!closed.get()) {
                    byte[] frame=readFrame(input);
                    verify(frame,true);
                    handlers.getReceiver().handle(handlers.getPacketFactory().read(frame));
                }
            } catch(Exception failure) {
                if(!closed.get()) {
                    abort();
                    handlers.getReceiver().handleError(new TransportException("SMB receive rejected"));
                }
            }
        }
        @Override public synchronized void write(SMBPacket<?,?> packet) throws TransportException {
            byte[] bytes=null;
            try {
                if(!isConnected()) throw denied();
                // Trusted adapter constructs requests; the serialized frame,
                // not a config flag or wrapper class, determines admission.
                var buffer=handlers.getSerializer().write(packet);
                int n=buffer.available();
                if(n<64 || n>MAX_FRAME) throw denied();
                bytes=Arrays.copyOfRange(buffer.array(),buffer.rpos(),buffer.rpos()+n);
                verify(bytes,false);
                OutputStream out=raw.getOutputStream();
                out.write(new byte[]{0,(byte)(n>>16),(byte)(n>>8),(byte)n});
                out.write(bytes); out.flush(); check();
            } catch(Exception failure) {
                abort(); throw new TransportException("SMB send rejected");
            } finally { if(bytes!=null) Arrays.fill(bytes,(byte)0); }
        }
        void abort() {
            closed.set(true); gate.fail(); crypto=null;
            try { raw.close(); } catch(IOException ignored) {}
            Thread timer=watchdog;
            if(timer!=null && timer!=Thread.currentThread()) timer.interrupt();
        }
        @Override public void disconnect() throws IOException {
            abort();
            boolean interrupted=Thread.interrupted();
            long start=System.nanoTime();
            try {
                for(Thread worker:new Thread[]{reader,watchdog}) {
                    if(worker==null || worker==Thread.currentThread()) continue;
                    while(worker.isAlive()) {
                        long left=1_000_000_000L-(System.nanoTime()-start);
                        if(left<=0) throw denied();
                        try { worker.join(Math.max(1,left/1_000_000L)); }
                        catch(InterruptedException failure) { interrupted=true; }
                    }
                }
                if(!raw.isClosed()) throw denied();
            } finally { if(interrupted) Thread.currentThread().interrupt(); }
        }
        @Override public boolean isConnected() {
            return !closed.get() && !gate.failed() && raw.isConnected() && !raw.isClosed();
        }
    }
}
