import com.hierynomus.mssmb2.*;
import com.hierynomus.smb.SMBPacket;
import com.hierynomus.smb.SMBPacketData;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.transport.TransportLayerFactory;
import com.hierynomus.protocol.transport.*;
import java.io.*;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Isolated, loopback-only SMBJ transport candidate. Not an admitted provider.
 * Bounds Direct TCP frames BEFORE allocation. Plaintext only for negotiation
 * and session setup; once sealed, exact-session encrypted transforms only.
 * SMBJ must still perform AEAD validation and authenticated response parsing.
 * This gate is not a substitute for checking decrypted compound/session
 * semantics, read-only CREATE masks or no-follow path containment.
 */
final class SmbEncryptedTransportCandidate
        implements TransportLayerFactory<SMBPacketData<?>,SMBPacket<?,?>> {
    private static final int MAX_FRAME=1024*1024, IO_MS=5000;
    private final int port;
    private final AtomicBoolean claimed=new AtomicBoolean();
    private final Gate gate=new Gate();
    private volatile Channel channel;

    SmbEncryptedTransportCandidate(int port) {
        if(port<1024 || port>65535) throw new IllegalArgumentException("Fixture port");
        this.port=port;
    }

    SmbConfig config() {
        return SmbConfig.builder().withDialects(SMB2Dialect.SMB_3_1_1)
            .withSigningEnabled(true).withSigningRequired(true).withEncryptData(true)
            .withDfsEnabled(false).withMultiProtocolNegotiate(false)
            .withBufferSize(65536).withTimeout(5,TimeUnit.SECONDS)
            .withSoTimeout(5,TimeUnit.SECONDS).withTransportLayerFactory(this).build();
    }

    @Override public TransportLayer<SMBPacket<?,?>> createTransportLayer(
            PacketHandlers<SMBPacketData<?>,SMBPacket<?,?>> handlers,SmbConfig config) {
        if(!claimed.compareAndSet(false,true)) throw new IllegalStateException("One transport only");
        Channel result=new Channel(handlers);
        channel=result;
        return result;
    }

    /** Call only after successful authenticate(), before any tree operation. */
    void seal(Session session) throws IOException {
        if(channel==null || !channel.isConnected() || session==null ||
            !session.getConnection().isConnected() ||
            session.getConnection().getNegotiatedProtocol().getDialect()!=SMB2Dialect.SMB_3_1_1 ||
            session.isGuest() || session.isAnonymous() || !session.isSigningRequired() ||
            !session.shouldEncryptData() || session.getSessionContext().getSigningKey()==null ||
            session.getSessionContext().getEncryptionKey()==null ||
            session.getSessionContext().getDecryptionKey()==null) {
            if(channel!=null) channel.abort();
            throw new IOException("SMB session admission rejected");
        }
        try { gate.seal(session.getSessionId()); }
        catch(IOException failure) { channel.abort(); throw failure; }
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
        synchronized void check(byte[] frame,boolean incoming) throws IOException {
            if(failed || !valid(frame,incoming)) { failed=true; throw denied(); }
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
        private volatile Thread reader;
        Channel(PacketHandlers<SMBPacketData<?>,SMBPacket<?,?>> handlers) { this.handlers=handlers; }
        @Override public void connect(InetSocketAddress target) throws IOException {
            if(!started.compareAndSet(false,true) || closed.get() || target.getPort()!=port ||
                !"127.0.0.1".equals(target.getHostString())) { abort(); throw denied(); }
            try {
                raw.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),port),IO_MS);
                raw.setSoTimeout(IO_MS);
                reader=new Thread(this::receive,"filerion-smb-candidate-reader");
                reader.setDaemon(true); reader.start();
            } catch(IOException | RuntimeException failure) { abort(); throw denied(); }
        }
        private void receive() {
            try {
                InputStream input=new BufferedInputStream(raw.getInputStream());
                while(!closed.get()) {
                    byte[] frame=readFrame(input);
                    gate.check(frame,true);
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
                gate.check(bytes,false);
                OutputStream out=raw.getOutputStream();
                out.write(new byte[]{0,(byte)(n>>16),(byte)(n>>8),(byte)n});
                out.write(bytes); out.flush();
            } catch(Exception failure) {
                abort(); throw new TransportException("SMB send rejected");
            } finally { if(bytes!=null) Arrays.fill(bytes,(byte)0); }
        }
        void abort() {
            closed.set(true); gate.fail();
            try { raw.close(); } catch(IOException ignored) {}
        }
        @Override public void disconnect() throws IOException {
            abort();
            Thread worker=reader;
            if(worker!=null && worker!=Thread.currentThread()) {
                try { worker.join(1000); }
                catch(InterruptedException failure) {
                    Thread.currentThread().interrupt(); throw denied();
                }
                if(worker.isAlive()) throw denied();
            }
            if(!raw.isClosed()) throw denied();
        }
        @Override public boolean isConnected() {
            return !closed.get() && !gate.failed() && raw.isConnected() && !raw.isClosed();
        }
    }
}
