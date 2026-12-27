import org.apache.commons.net.ftp.FTPSClient;
import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPReply;
import javax.net.ssl.*;
import java.net.Socket;
import java.net.InetAddress;
import java.io.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.Certificate;
import java.time.Duration;
import java.util.Arrays;

/** Exact Commons Net candidate; disposable loopback only, no product adoption.
 * Explicit TLS, explicit fixture trust and endpoint checking, EPSV only,
 * same peer and exact control leaf on the protected data socket.
 */
public final class FtpsCandidateProbe {
    private static final byte[] BODY="FILERION-FTPS-FIXTURE\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static void require(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static final class Client extends FTPSClient {
        private byte[] controlPin;
        private Socket pendingData;
        boolean dataIdentityRejected;
        Client(SSLContext trust) {
            super(false,trust);
            setAuthValue("TLS");
            setEndpointCheckingEnabled(true);
            setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});
            setConnectTimeout(5000);
            setDefaultTimeout(5000);
            setDataTimeout(Duration.ofSeconds(5));
            setUseEPSVwithIPv4(true);
            setIpAddressFromPasvResponse(false);
            setRemoteVerificationEnabled(true);
            setControlEncoding("UTF-8");
        }
        private static byte[] digest(SSLSession session) throws IOException {
            try {
                return MessageDigest.getInstance("SHA-256").digest(
                    session.getPeerCertificates()[0].getEncoded());
            } catch (Exception failure) { throw new IOException("TLS peer identity unavailable"); }
        }
        void start(int port) throws IOException {
            if (port<1024 || port>65535) throw new IOException("Fixture port");
            connect("127.0.0.1",port);
            if (!FTPReply.isPositiveCompletion(getReplyCode()) || !(_socket_ instanceof SSLSocket tls)
                || !getRemoteAddress().isLoopbackAddress()) throw new IOException("Control TLS rejected");
            controlPin=digest(tls.getSession());
            setSoTimeout(5000);
            if (!login("fixture","fixture-only")) throw new IOException("Fixture authentication failed");
            execPBSZ(0);
            execPROT("P");
            enterLocalPassiveMode();
            if (!setFileType(FTP.BINARY_FILE_TYPE)) throw new IOException("Binary mode rejected");
        }
        @Override public int pasv() throws IOException {
            throw new IOException("EPSV required; no PASV fallback");
        }
        @Override protected void _prepareDataSocket_(Socket socket) throws IOException {
            pendingData=socket;
            if (!(socket instanceof SSLSocket tls) || controlPin==null ||
                !socket.getInetAddress().equals(getRemoteAddress()))
                throw new IOException("Data socket rejected");
            SSLParameters parameters=tls.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(parameters);
        }
        @Override protected Socket _openDataConnection_(String command,String arg) throws IOException {
            if (!"RETR".equals(command) || !"/payload.txt".equals(arg) || controlPin==null)
                throw new IOException("Fixture command rejected");
            try {
                Socket result=super._openDataConnection_(command,arg);
                if (!(result instanceof SSLSocket tls)) throw new IOException("Data TLS missing");
                if (!MessageDigest.isEqual(controlPin,digest(tls.getSession()))) {
                    dataIdentityRejected=true;
                    throw new IOException("Data TLS peer differs");
                }
                return result;
            } catch (IOException | RuntimeException failure) {
                if (pendingData!=null) try { pendingData.close(); } catch (IOException ignored) {}
                throw failure;
            } finally { pendingData=null; }
        }
        void stop() throws IOException {
            if (isConnected()) disconnect();
        }
    }

    private static SSLContext trust(String... files) throws Exception {
        KeyStore ks=KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null,null);
        for (int i=0;i<files.length;i++) {
            try (InputStream in=Files.newInputStream(Path.of(files[i]))) {
                Certificate cert=CertificateFactory.getInstance("X.509").generateCertificate(in);
                ks.setCertificateEntry("fixture-"+i,cert);
            }
        }
        TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(ks);
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,tm.getTrustManagers(),null);
        return ctx;
    }

    public static void main(String[] args) throws Exception {
        require(args.length==4,"Fixture argument count");
        SSLContext context=trust(args[2],args[3]);
        Client valid=new Client(context);
        try {
            valid.start(Integer.parseInt(args[0]));
            byte[] bytes;
            try (InputStream in=valid.retrieveFileStream("/payload.txt")) {
                require(in!=null,"Missing protected data stream");
                bytes=in.readNBytes(65537);
            }
            require(bytes.length<=65536 && Arrays.equals(bytes,BODY),"Unexpected fixture bytes");
            require(valid.completePendingCommand(),"Missing terminal success reply");
        } finally { valid.stop(); }
        System.out.println("FTPS_FIXTURE explicit_tls_epsv_read passed");
        Client mismatched=new Client(context);
        try {
            mismatched.start(Integer.parseInt(args[1]));
            try (InputStream ignored=mismatched.retrieveFileStream("/payload.txt")) {
                throw new AssertionError("Different data identity admitted");
            } catch (IOException expected) {
                require(mismatched.dataIdentityRejected,"Not an actual data leaf denial");
            }
        } finally { mismatched.stop(); }
        System.out.println("FTPS_FIXTURE different_trusted_data_leaf rejected");
        System.out.println("FTPS_FIXTURE_RESULT 2/2");
    }
}
