import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.mssmb2.*;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.*;
import com.hierynomus.smbj.paths.PathResolver;
import java.io.IOException;
import java.util.EnumSet;

/** Only exposes the non-leasing, existing-only open operation. Use the exact
 * tree already admitted by the transport. No default symlink resolver.
 * Server-side account/share must still be read-only; no atomic ancestor check.
 */
final class SmbScopedDiskCandidate {
    private final DiskShare local;
    private final SmbReadScopeCandidate scope;
    SmbScopedDiskCandidate(Session session,Share connected,SmbReadScopeCandidate scope) throws IOException {
        if(!(connected instanceof DiskShare) ||
            connected.getTreeConnect().getSession()!=session ||
            connected.getTreeConnect().isDfsShare() ||
            !scope.host().equals(connected.getSmbPath().getHostname()) ||
            !scope.share().equals(connected.getSmbPath().getShareName()) ||
            (connected.getSmbPath().getPath()!=null && !connected.getSmbPath().getPath().isEmpty()))
            throw new IOException("SMB tree rejected");
        this.scope=scope;
        local=new DiskShare(connected.getSmbPath(),connected.getTreeConnect(),PathResolver.LOCAL);
    }
    DiskEntry open(String path,boolean directory) throws IOException {
        if(!scope.pathAllowed(path,directory)) throw new IOException("SMB path rejected");
        DiskEntry entry=null;
        try {
            // Do not call openDirectory: library may request a directory lease.
            entry=local.open(path,EnumSet.of(AccessMask.FILE_READ_DATA,AccessMask.FILE_READ_ATTRIBUTES),
                EnumSet.noneOf(FileAttributes.class),EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
                SMB2CreateDisposition.FILE_OPEN,EnumSet.of(SMB2CreateOptions.FILE_OPEN_REPARSE_POINT,
                    directory?SMB2CreateOptions.FILE_DIRECTORY_FILE:SMB2CreateOptions.FILE_NON_DIRECTORY_FILE));
            var info=entry.getFileInformation();
            if((info.getBasicInformation().getFileAttributes()&0x400L)!=0 ||
                info.getStandardInformation().isDeletePending() ||
                info.getStandardInformation().isDirectory()!=directory ||
                (directory && !(entry instanceof Directory)) || (!directory && !(entry instanceof File)))
                throw new IOException("SMB entry rejected");
            return entry;
        } catch(Exception failure) {
            if(entry!=null) try { entry.close(); } catch(Exception ignored) {}
            throw new IOException("SMB scoped open rejected");
        }
    }
}
