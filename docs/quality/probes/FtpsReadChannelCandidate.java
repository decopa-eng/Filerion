import org.apache.commons.net.ftp.FTPSClient;
import org.apache.commons.net.ftp.FTP;
import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.security.MessageDigest;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Isolated loopback carrier; no product trust injection or external endpoint.
 * Commons Net handles the control channel; data sockets are explicitly owned
 * so cancellation also covers connection establishment and TLS negotiation.
 */
final class FtpsReadChannelCandidate implements AutoCloseable {
    private static final int IO_MS=5000, LINE=16384, LIST_BYTES=512*1024;
    private static final long MAX_BYTES=32L*1024*1024, DEADLINE=30_000_000_000L;
    private static final Pattern EPSV=Pattern.compile("229 [^\\r\\n]*\\(\\|\\|\\|([1-9][0-9]{0,4})\\|\\)[ ]*");
    private final Thread owner=Thread.currentThread();
    private final long started=System.nanoTime();
    private final BooleanSupplier cancelled;
    private final AtomicBoolean stopped=new AtomicBoolean(),closed=new AtomicBoolean();
    private final AtomicBoolean controlClaimed=new AtomicBoolean();
    private final Timer watchdog=new Timer("filerion-ftps-fixture-deadline",true);
    private final SSLContext context;
    private final String approvedHost;
    private final InetAddress approvedAddress;
    private final Client client;
    private volatile Socket controlRaw,dataRaw;
    private byte[] controlPin;
    private boolean pending, streamOpen;
    boolean dataIdentityRejected;
    @FunctionalInterface interface Visitor { void line(String line) throws IOException; }

    private FtpsReadChannelCandidate(SSLContext trust,String host,InetAddress address,BooleanSupplier cancelled) {
        context=trust; approvedHost=host; approvedAddress=address;
        this.cancelled=cancelled; client=new Client(trust);
        watchdog.scheduleAtFixedRate(new TimerTask(){
            @Override public void run(){ if (shouldStop()) abort(); }
        },0,50);
    }
    private boolean shouldStop(){
        if (closed.get() || stopped.get() || owner.isInterrupted() ||
            System.nanoTime()-started>=DEADLINE) return true;
        try { return cancelled.getAsBoolean(); } catch(RuntimeException failure){ return true; }
    }
    private static void closeSocket(Socket s) {
        if(s!=null) try { s.close(); } catch(IOException ignored){}
    }
    private void abort(){ stopped.set(true); closeSocket(dataRaw); closeSocket(controlRaw); }
    private void check() throws IOException {
        if(Thread.currentThread()!=owner || shouldStop()) {
            abort(); throw new IOException("FTPS candidate stopped");
        }
    }
    private void idle() throws IOException {
        check(); if(pending || streamOpen || controlPin==null) throw new IOException("FTPS state rejected");
    }

    private final class Client extends FTPSClient {
        private int replies;
        Client(SSLContext trust) {
            super(false,trust);
            setAuthValue("TLS"); setEndpointCheckingEnabled(true);
            setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});
            setConnectTimeout(IO_MS); setDefaultTimeout(IO_MS);
            setStrictReplyParsing(true); setStrictMultilineParsing(true);
            setControlEncoding("UTF-8");
            // Publish the owned socket before connect; recheck after publication.
            setSocketFactory(new javax.net.SocketFactory() {
                @Override public Socket createSocket() throws IOException {
                    check();
                    if(!controlClaimed.compareAndSet(false,true))
                        throw new IOException("Control socket already claimed");
                    Socket raw=new Socket(Proxy.NO_PROXY);
                    controlRaw=raw;
                    check();
                    return raw;
                }
                @Override public Socket createSocket(String host,int port) throws IOException {
                    throw new IOException("Unexpected socket factory path");
                }
                @Override public Socket createSocket(String host,int port,InetAddress local,int localPort) throws IOException {
                    throw new IOException("Unexpected socket factory path");
                }
                @Override public Socket createSocket(InetAddress host,int port) throws IOException {
                    throw new IOException("Unexpected socket factory path");
                }
                @Override public Socket createSocket(InetAddress host,int port,InetAddress local,int localPort) throws IOException {
                    throw new IOException("Unexpected socket factory path");
                }
            });
        }
        /** Both pre-TLS and protected control readers pass through this bound.
         * Retain the original reader so its read-ahead is not discarded.
         */
        @Override public int getReply() throws IOException {
            check();
            if (++replies>256) throw new IOException("FTPS reply count exceeded");
            if(controlRaw==null) throw new IOException("Unowned control socket");
            BufferedReader source=_controlInput_;
            if (source==null) throw new IOException("Missing reply reader");
            _controlInput_=new BufferedReader(source,1) {
                private int lines,total;
                @Override public String readLine() throws IOException {
                    if(++lines>64) throw new IOException("FTPS reply lines exceeded");
                    StringBuilder line=new StringBuilder();
                    while(true) {
                        check();
                        int c=source.read();
                        if(c<0) throw new EOFException("Truncated reply");
                        if(++total>65536) throw new IOException("FTPS reply bound");
                        if(c=='\r') {
                            if(source.read()!='\n') throw new IOException("Invalid reply framing");
                            if(++total>65536) throw new IOException("FTPS reply bound");
                            return line.toString();
                        }
                        if(c=='\n' || c==0xfffd || Character.isISOControl(c) || line.length()>=LINE)
                            throw new IOException("Invalid reply");
                        line.append((char)c);
                    }
                }
            };
            try { int code=super.getReply(); check(); return code; }
            finally { _controlInput_=source; }
        }
        @Override protected void execAUTH() throws IOException {
            if(sendCommand("AUTH","TLS")!=234) throw new IOException("Explicit TLS required");
        }
        byte[] leaf() throws IOException {
            if (!(_socket_ instanceof SSLSocket tls) || !approvedAddress.equals(getRemoteAddress()))
                throw new IOException("Control TLS rejected");
            return digest(tls.getSession());
        }
        // Avoid an immutable password String or a protocol-command event.
        // The TLS writer/provider may still retain internal copies.
        void authenticate(String account,char[] password) throws IOException {
            check();
            if(controlPin==null || !(_socket_ instanceof SSLSocket) ||
                !validCredential(account,password)) throw new IOException("Credential rejected");
            if(sendCommand("USER",account)!=331) throw new IOException("Password authentication required");
            check();
            _controlOutput_.write("PASS ");
            _controlOutput_.write(password,0,password.length);
            _controlOutput_.write("\r\n");
            _controlOutput_.flush();
            if(getReply()!=230) throw new IOException("Authentication rejected");
            check();
        }
    }

    private static byte[] digest(SSLSession session) throws IOException {
        try { return MessageDigest.getInstance("SHA-256").digest(session.getPeerCertificates()[0].getEncoded()); }
        catch(Exception failure){ throw new IOException("TLS identity unavailable"); }
    }
    static boolean validCredential(String account,char[] password) {
        if(account==null || account.length()<1 || account.length()>128 ||
            account.chars().anyMatch(c->c<33 || c>126) ||
            password==null || password.length<1 || password.length>1024) return false;
        for(char c:password) if(c<32 || c>126) return false;
        return true;
    }
    static boolean lanEndpoint(String host,InetAddress address,int port) {
        if(address==null || !host.equals(address.getHostAddress()) || port<1 || port>65535) return false;
        byte[] bytes=address.getAddress();
        if(bytes.length!=4) return false;
        int a=bytes[0]&255,b=bytes[1]&255;
        return a==10 || (a==172 && b>=16 && b<=31) || (a==192 && b==168) || (a==169 && b==254);
    }
    static FtpsReadChannelCandidate open(SSLContext trust,int port,BooleanSupplier cancelled) throws IOException {
        if(port<1024 || port>65535) throw new IOException("Fixture port");
        return openApproved(trust,"127.0.0.1",InetAddress.getByAddress(new byte[]{127,0,0,1}),
            port,"fixture","fixture-only".toCharArray(),cancelled);
    }
    /** LAN candidate uses only default platform trust and exact IP SAN checking.
     * No caller-supplied trust manager, certificate bypass or public DNS.
     * Takes ownership of password even on admission failure.
     */
    static FtpsReadChannelCandidate openLan(String host,InetAddress address,int port,String account,
                                             char[] password,BooleanSupplier cancelled) throws IOException {
        try {
            if(!lanEndpoint(host,address,port) || !validCredential(account,password))
                throw new IOException("LAN approval rejected");
            SSLContext trust=SSLContext.getInstance("TLS");
            trust.init(null,null,null);
            return openApproved(trust,host,address,port,account,password,cancelled);
        } catch(Exception failure) {
            throw new IOException("FTPS LAN connection rejected");
        } finally { if(password!=null) java.util.Arrays.fill(password,'\0'); }
    }
    private static FtpsReadChannelCandidate openApproved(SSLContext trust,String host,InetAddress address,
        int port,String account,char[] password,BooleanSupplier cancelled) throws IOException {
        FtpsReadChannelCandidate result=null;
        try {
            if(!validCredential(account,password)) throw new IOException("Credential rejected");
            result=new FtpsReadChannelCandidate(trust,host,address,cancelled);
            result.check();
            result.client.connect(host,port);
            result.controlPin=result.client.leaf();
            result.client.setSoTimeout(IO_MS);
            try { result.client.authenticate(account,password); }
            finally { java.util.Arrays.fill(password,'\0'); }
            result.client.execPBSZ(0); result.client.execPROT("P");
            if(!result.client.setFileType(FTP.BINARY_FILE_TYPE)) throw new IOException("Binary required");
            result.check();
            return result;
        } catch(Exception failure) {
            if(result!=null) try { result.close(); } catch(IOException ignored){}
            throw new IOException("FTPS candidate connection rejected");
        } finally { java.util.Arrays.fill(password,'\0'); }
    }
    private static void literal(String path) throws IOException {
        if(path==null || !path.startsWith("/") || path.length()>8192 ||
           path.getBytes(StandardCharsets.UTF_8).length>8192 ||
           !StandardCharsets.UTF_8.newEncoder().canEncode(path) ||
           path.chars().anyMatch(Character::isISOControl) || path.indexOf('\\')>=0 ||
           path.indexOf('*')>=0 || path.indexOf('?')>=0)
            throw new IOException("FTPS nonliteral path");
        if(path.equals("/")) return;
        String[] parts=path.substring(1).split("/",-1);
        if(parts.length>32) throw new IOException("FTPS path depth");
        for(String part:parts) if(part.isEmpty() || part.equals(".") || part.equals(".."))
            throw new IOException("FTPS nonliteral component");
    }
    String mlst(String path) throws IOException {
        idle(); literal(path);
        if(client.sendCommand("MLST",path)!=250) throw new IOException("MLST rejected");
        String[] lines=client.getReplyStrings();
        if(lines.length!=3 || !lines[0].startsWith("250-") ||
           !lines[1].startsWith(" ") || !lines[2].startsWith("250 "))
            throw new IOException("Ambiguous MLST reply");
        return lines[1].substring(1);
    }
    private SSLSocket data(String command,String path) throws IOException {
        idle(); literal(path);
        if(!command.equals("MLSD") && !command.equals("RETR")) throw new IOException("FTPS command rejected");
        if(client.sendCommand("EPSV")!=229) throw new IOException("EPSV required");
        String[] reply=client.getReplyStrings();
        if(reply.length!=1) throw new IOException("Ambiguous EPSV reply");
        var match=EPSV.matcher(reply[0]);
        if(!match.matches()) throw new IOException("Invalid EPSV reply");
        int port=Integer.parseInt(match.group(1));
        if(port<1024 || port>65535) throw new IOException("Data port rejected");
        Socket raw=new Socket(Proxy.NO_PROXY); dataRaw=raw;
        try {
            check();
            raw.connect(new InetSocketAddress(client.getRemoteAddress(),port),IO_MS);
            raw.setSoTimeout(IO_MS);
            int code=client.sendCommand(command,path);
            if(code!=125 && code!=150) throw new IOException("Data command rejected");
            SSLSocket tls=(SSLSocket)context.getSocketFactory().createSocket(raw,approvedHost,port,true);
            tls.setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});
            SSLParameters params=tls.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(params);
            tls.startHandshake(); check();
            if(!MessageDigest.isEqual(controlPin,digest(tls.getSession()))) {
                dataIdentityRejected=true; throw new IOException("Data TLS peer differs");
            }
            pending=true; streamOpen=true;
            return tls;
        } catch(IOException | RuntimeException failure) {
            abort(); throw new IOException("FTPS data connection rejected");
        }
    }

    void mlsd(String path,Visitor visit) throws IOException {
        SSLSocket tls=data("MLSD",path);
        int count=0,total=0;
        try(SSLSocket owned=tls; InputStream in=new BufferedInputStream(owned.getInputStream())) {
            while(true) {
                check();
                ByteArrayOutputStream line=new ByteArrayOutputStream();
                int c=in.read();
                if(c<0) break;
                while(c!='\r') {
                    if(c<0 || c=='\n' || line.size()>=LINE || ++total>LIST_BYTES)
                        throw new IOException("MLSD framing bound");
                    line.write(c); check(); c=in.read();
                }
                if(in.read()!='\n' || (total+=2)>LIST_BYTES || ++count>512)
                    throw new IOException("MLSD framing bound");
                String decoded=StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(line.toByteArray())).toString();
                visit.line(decoded);
            }
        } catch(IOException | RuntimeException failure) {
            abort(); throw new IOException("FTPS listing rejected");
        } finally { streamOpen=false; closeSocket(dataRaw); dataRaw=null; }
        completeRead();
    }
    InputStream openRead(String path) throws IOException {
        SSLSocket tls=data("RETR",path);
        try {
            return new FilterInputStream(tls.getInputStream()){
                private long total;
                private boolean released,eof;
                @Override public int read() throws IOException {
                    byte[] one=new byte[1]; int n=read(one,0,1); return n<0?-1:one[0]&255;
                }
                @Override public int read(byte[] b,int off,int len) throws IOException {
                    check(); if(released) throw new IOException("Stream closed");
                    java.util.Objects.checkFromIndexSize(off,len,b.length);
                    if(len==0) return 0;
                    int request=(int)Math.min(len,MAX_BYTES-total+1);
                    int n=super.read(b,off,request); check();
                    if(n==0 || n< -1 || n>request || n>MAX_BYTES-total) {
                        abort(); throw new IOException("FTPS stream bound");
                    }
                    if(n<0) eof=true; else total+=n;
                    return n;
                }
                @Override public long skip(long count) throws IOException { throw new IOException("Skip disabled"); }
                @Override public boolean markSupported(){ return false; }
                @Override public synchronized void mark(int limit){}
                @Override public synchronized void reset() throws IOException { throw new IOException("Reset disabled"); }
                @Override public void close() throws IOException {
                    if(released) return; released=true;
                    try { if(!eof) abort(); super.close(); tls.close(); check(); }
                    finally { streamOpen=false; closeSocket(dataRaw); dataRaw=null; }
                }
            };
        } catch(IOException | RuntimeException failure) { abort(); throw new IOException("FTPS stream rejected"); }
    }
    void completeRead() throws IOException {
        check();
        if(!pending || streamOpen) throw new IOException("FTPS completion state");
        try {
            int code=client.getReply();
            if(code!=226 && code!=250) throw new IOException("FTPS terminal reply rejected");
            pending=false; check();
        } catch(IOException | RuntimeException failure) {
            abort(); throw new IOException("FTPS completion rejected");
        }
    }
    @Override public void close() throws IOException {
        if(!closed.compareAndSet(false,true)) return;
        watchdog.cancel(); abort();
        client.disconnect();
    }
}
