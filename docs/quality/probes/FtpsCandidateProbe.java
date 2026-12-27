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

    /** Cancel after TCP accept and before greeting; confirm actual peer EOF. */
    private static void cancelledBeforeGreeting(SSLContext trust) throws Exception {
        var accepted=new java.util.concurrent.CountDownLatch(1);
        var cancelled=new java.util.concurrent.atomic.AtomicBoolean(false);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try (var listener=new java.net.ServerSocket(0,1,InetAddress.getByAddress(new byte[]{127,0,0,1}))) {
            listener.setSoTimeout(4000);
            var server=pool.submit(()->{
                try (Socket peer=listener.accept()) {
                    peer.setSoTimeout(4000);
                    accepted.countDown();
                    return peer.getInputStream().read()==-1;
                }
            });
            var client=pool.submit(()->{
                try (var unexpected=FtpsReadChannelCandidate.open(trust,listener.getLocalPort(),cancelled::get)) {
                    return false;
                } catch (IOException expected) { return cancelled.get(); }
            });
            require(accepted.await(3,java.util.concurrent.TimeUnit.SECONDS),"TCP accept not observed");
            cancelled.set(true);
            require(client.get(3,java.util.concurrent.TimeUnit.SECONDS),"Cancelled connect not rejected");
            require(server.get(3,java.util.concurrent.TimeUnit.SECONDS),"Control socket not closed");
        } finally {
            cancelled.set(true);
            pool.shutdownNow();
            require(pool.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS),"Fixture cleanup incomplete");
        }
        System.out.println("FTPS_FIXTURE cancellation_before_greeting passed");
    }

    public static void main(String[] args) throws Exception {
        require(args.length==4,"Fixture argument count");
        SSLContext context=trust(args[2],args[3]);
        require(FtpsReadChannelCandidate.lanEndpoint("192.168.1.2",
            InetAddress.getByAddress(new byte[]{(byte)192,(byte)168,1,2}),21),"LAN gate");
        require(!FtpsReadChannelCandidate.lanEndpoint("8.8.8.8",
            InetAddress.getByAddress(new byte[]{8,8,8,8}),21),"Public gate");
        require(!FtpsReadChannelCandidate.validCredential("reader","x\r\nDELE a".toCharArray()),
            "Credential command injection");
        require(!FtpsReadChannelCandidate.validCredential("reader\nUSER x","pass".toCharArray()),
            "Account command injection");
        char[] rejected="fixture".toCharArray();
        try {
            FtpsReadChannelCandidate.openLan("127.0.0.1",InetAddress.getByAddress(new byte[]{127,0,0,1}),
                21,"reader",rejected,()->false);
            throw new AssertionError("Loopback admitted as LAN");
        } catch(IOException expected) {
            for(char c:rejected) require(c==0,"Rejected password retained");
        }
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
        cancelledBeforeGreeting(context);
        System.out.println("FTPS_FIXTURE_RESULT 3/3");
    }
}
