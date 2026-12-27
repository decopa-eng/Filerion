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
        try (var valid=FtpsReadChannelCandidate.open(context,Integer.parseInt(args[0]),()->false)) {
            require(valid.mlst("/").equals("type=dir; /"),"MLST root");
            java.util.ArrayList<String> rows=new java.util.ArrayList<>();
            valid.mlsd("/",rows::add);
            require(rows.equals(java.util.List.of("type=file;size="+BODY.length+
                ";modify=20261227123456;unique=fixture; payload.txt")),"MLSD listing");
            byte[] bytes;
            try (InputStream in=valid.openRead("/payload.txt")) {
                require(in!=null,"Missing protected data stream");
                bytes=in.readNBytes(65537);
            }
            require(bytes.length<=65536 && Arrays.equals(bytes,BODY),"Unexpected fixture bytes");
            valid.completeRead();
            require(valid.mlst("/payload.txt").equals("type=file;size="+BODY.length+
                ";modify=20261227123456;unique=fixture; /payload.txt"),"MLST file");
        }
        System.out.println("FTPS_FIXTURE explicit_tls_epsv_read passed");
        try (var mismatched=FtpsReadChannelCandidate.open(context,Integer.parseInt(args[1]),()->false)) {
            try (InputStream ignored=mismatched.openRead("/payload.txt")) {
                throw new AssertionError("Different data identity admitted");
            } catch (IOException expected) {
                require(mismatched.dataIdentityRejected,"Not an actual data leaf denial");
            }
        }
        System.out.println("FTPS_FIXTURE different_trusted_data_leaf rejected");
        System.out.println("FTPS_FIXTURE_RESULT 2/2");
    }
}
