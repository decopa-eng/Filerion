import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.share.Directory;
import com.hierynomus.smbj.share.File;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Actual disposable local Samba SMB3.1.1 session, no external server. */
public final class SmbServerFixtureProbe {
    private static final byte[] EXPECTED="FILERION-SMB3-FIXTURE\n".getBytes(StandardCharsets.US_ASCII);
    private static void require(boolean value,String stage) throws IOException {
        if(!value) throw new IOException(stage);
    }
    public static void main(String[] args) throws Exception {
        require(args.length==1 && args[0].matches("[a-z_][a-z0-9_-]{0,31}"),"Fixture account");
        char[] password=new char[64];
        int count=0;
        try {
            var reader=new InputStreamReader(System.in,StandardCharsets.US_ASCII);
            for(int c;(c=reader.read())!=-1 && c!='\n';) {
                require(count<password.length && c>=33 && c<=126,"Fixture password");
                password[count++]=(char)c;
            }
            require(count==48,"Fixture password length");
            char[] owned=Arrays.copyOf(password,count);
            var scope=new SmbReadScopeCandidate("Documents","files");
            var factory=new SmbEncryptedTransportCandidate(1445,()->false,scope);
            try(var client=new SMBClient(factory.config());
                var connection=client.connect("127.0.0.1",1445)) {
                System.out.println("SMB_SERVER_STAGE negotiated");
                var auth=new AuthenticationContext(args[0],owned,"WORKGROUP");
                com.hierynomus.smbj.session.Session session;
                try { session=connection.authenticate(auth); }
                finally { Arrays.fill(owned,'\0'); Arrays.fill(auth.getPassword(),'\0'); }
                System.out.println("SMB_SERVER_STAGE authentication_returned");
                try(session) {
                    System.out.println(session.getSessionContext().isEncryptData()
                        ? "SMB_SERVER_STAGE server_session_encryption_required"
                        : "SMB_SERVER_STAGE session_encryption_not_required");
                    System.out.println(session.isSigningRequired()
                        ? "SMB_SERVER_STAGE separate_session_signing_required"
                        : "SMB_SERVER_STAGE separate_session_signing_not_required");
                    factory.seal(session);
                    System.out.println("SMB_SERVER_STAGE authenticated_encrypted_session");
                    try(var share=session.connectShare("Documents")) {
                        System.out.println("SMB_SERVER_STAGE tree_connected");
                        var disk=new SmbScopedDiskCandidate(session,share,scope);
                        try(var root=disk.open("",true)) {}
                        System.out.println("SMB_SERVER_STAGE root_observed");
                        var names=new HashSet<String>();
                        try(var directory=(Directory)disk.open("files",true)) {
                            int entries=0;
                            for(var row:directory) {
                                require(++entries<=512,"Directory bound");
                                require(names.add(row.getFileName()),"Duplicate fixture entry");
                            }
                        }
                        require(names.contains("payload.txt"),"Missing listed fixture");
                        System.out.println("SMB_SERVER_STAGE listed");
                        try(var file=(File)disk.open("files\\payload.txt",false)) {
                            var before=file.getFileInformation();
                            require(before.getStandardInformation().getEndOfFile()==EXPECTED.length,
                                "File length");
                            byte[] bytes=new byte[EXPECTED.length+1];
                            int n=0;
                            while(n<bytes.length) {
                                int next=file.read(bytes,n,n,bytes.length-n);
                                if(next==-1) break;
                                require(next>0 && next<=bytes.length-n,"Invalid read length");
                                n+=next;
                            }
                            require(n==EXPECTED.length && Arrays.equals(EXPECTED,Arrays.copyOf(bytes,n)),
                                "Fixture body mismatch");
                            var after=file.getFileInformation();
                            require(before.getInternalInformation().getIndexNumber()==after.getInternalInformation().getIndexNumber() &&
                                before.getStandardInformation().getEndOfFile()==after.getStandardInformation().getEndOfFile() &&
                                before.getBasicInformation().getChangeTime().equals(after.getBasicInformation().getChangeTime()) &&
                                before.getBasicInformation().getLastWriteTime().equals(after.getBasicInformation().getLastWriteTime()),
                                "File changed");
                        }
                        System.out.println("SMB_SERVER_STAGE same_handle_read");
                        try(var rejected=disk.open("files\\outside-link.txt",false)) {
                            throw new AssertionError("Symlink admitted");
                        } catch(IOException expected) {
                            // Server may hide the entry or return a reparse error.
                        }
                    }
                }
            } finally { Arrays.fill(owned,'\0'); }
            System.out.println("SMB_SERVER_FIXTURE encrypted_list_read_and_no_follow passed");
            System.out.println("SMB_SERVER_RESULT 1/1");
        } finally { Arrays.fill(password,'\0'); }
    }
}
