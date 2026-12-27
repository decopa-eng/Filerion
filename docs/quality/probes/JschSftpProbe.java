import com.jcraft.jsch.JSch;
import com.jcraft.jsch.SftpATTRS;
import java.io.InputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

/** Exercise the same candidate channel that will be adapted to the app policy
 * after qualification. Only generated loopback fixture credentials. */
public final class JschSftpProbe {
    private static final String HOST = "127.0.0.1";
    private static final int MAX_BYTES = 65536;
    private static final byte[] EXPECTED = "FILERION-SFTP-FIXTURE\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    private static void require(boolean condition,String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static InetAddress loopback() throws Exception {
        return InetAddress.getByAddress(new byte[]{127,0,0,1});
    }
    private static void wrongPin(JSch client,String user,int port,byte[] digest) throws Exception {
        byte[] changed=digest.clone();
        changed[0]^=1;
        var pin=new JschReadChannelCandidate.Pin(HOST,port,changed);
        try (var ignored=JschReadChannelCandidate.open(client,user,HOST,loopback(),port,pin,()->false)) {
            throw new AssertionError("Wrong pin accepted");
        } catch (IOException expected) {
            require(pin.rejected() && !pin.matched(),"Failure was not an actual host-key denial");
        }
        System.out.println("SFTP_FIXTURE wrong_host_key rejected");
    }
    private static void readOnly(JSch client,String user,int port,byte[] digest,String root) throws Exception {
        var pin=new JschReadChannelCandidate.Pin(HOST,port,digest);
        try (var channel=JschReadChannelCandidate.open(client,user,HOST,loopback(),port,pin,()->false)) {
            require(pin.matched(),"Unqualified SSH negotiation");
            require(channel.lstat(root).isDir() && root.equals(channel.realpath(root)),"Fixture root changed");
            Set<String> names=new HashSet<>();
            channel.list(root,(name,attrs)->{
                if (name.equals(".") || name.equals("..") || attrs.isLink()) return;
                if (!name.matches("[A-Za-z0-9_.-]{1,80}") || !names.add(name))
                    throw new IOException("Unexpected entry");
            });
            require(names.equals(Set.of("payload.txt")),"Bounded listing or link filtering failed");
            String path=root+"/payload.txt";
            try { channel.lstat(root+"/*"); throw new AssertionError("Wildcard accepted"); }
            catch (IOException expected) {}
            SftpATTRS before=channel.lstat(path);
            int required=SftpATTRS.SSH_FILEXFER_ATTR_SIZE | SftpATTRS.SSH_FILEXFER_ATTR_PERMISSIONS |
                SftpATTRS.SSH_FILEXFER_ATTR_ACMODTIME;
            require((before.getFlags()&required)==required && before.isReg() && !before.isLink() &&
                before.getSize()==EXPECTED.length && path.equals(channel.realpath(path)),"Unexpected file identity");
            byte[] data;
            try (InputStream in=channel.openRead(path)) { data=in.readNBytes(MAX_BYTES+1); }
            SftpATTRS after=channel.lstat(path);
            require(data.length<=MAX_BYTES && Arrays.equals(data,EXPECTED) &&
                (after.getFlags()&required)==required && after.isReg() && !after.isLink() &&
                before.getSize()==after.getSize() && before.getMTime()==after.getMTime() &&
                path.equals(channel.realpath(path)),"Readback or observed attributes differ");
            require(channel.lstat(root+"/link.txt").isLink(),"Link fixture missing");
        }
        System.out.println("SFTP_FIXTURE strict_kex_pinned_read_only passed");
    }
    public static void main(String[] args) throws Exception {
        require(args.length==5,"Fixture argument count");
        String user=args[0],root=args[3];
        int port=Integer.parseInt(args[1]);
        require(port>=1024 && port<=65535 && root.startsWith("/tmp/filerion-sftp-") &&
            root.matches("/[A-Za-z0-9_./-]+"),"Fixture boundary");
        byte[] digest=Base64.getDecoder().decode(args[2]);
        require(digest.length==32,"Invalid fixture fingerprint");
        require(JschReadChannelCandidate.lanEndpoint("192.168.1.2",
            InetAddress.getByAddress(new byte[]{(byte)192,(byte)168,1,2}),22),"LAN address rejected");
        require(!JschReadChannelCandidate.lanEndpoint("127.0.0.1",loopback(),22),"Loopback admitted to LAN");
        require(!JschReadChannelCandidate.lanEndpoint("8.8.8.8",
            InetAddress.getByAddress(new byte[]{8,8,8,8}),22),"Public address admitted");
        JSch client=new JSch();
        try {
            client.addIdentity(args[4]);
            wrongPin(client,user,port,digest);
            readOnly(client,user,port,digest,root);
        } finally { client.removeAllIdentity(); }
        System.out.println("SFTP_FIXTURE_RESULT 2/2");
    }
}
