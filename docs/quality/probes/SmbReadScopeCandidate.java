import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.util.Arrays;
import java.util.Locale;

/** Conservative fixture scope. Actual server containment and read-only account
 * are still required; observed directory prefixes are not atomic traversal.
 */
final class SmbReadScopeCandidate {
    static final long READ_ACCESS=0x81L;
    static final long NO_FOLLOW=0x00200000L;
    private final String host,share,root,unc;
    private final java.net.InetAddress address;
    private boolean attempted,pending,failed;
    private long message,tree;
    SmbReadScopeCandidate(String share,String root) { this("127.0.0.1",share,root); }
    SmbReadScopeCandidate(String host,String share,String root) {
        address=numericAddress(host);
        if(address==null || !component(share) || share.length()>80 || share.indexOf('$')>=0 ||
            java.util.Set.of("IPC","PRINT","ADMIN").contains(share.toUpperCase(Locale.ROOT)) ||
            !literal(root)) throw new IllegalArgumentException("Invalid fixture scope");
        this.host=host; this.share=share; this.root=root;
        unc="\\\\"+host+"\\"+share;
    }
    String host(){return host;}
    String share(){return share;}
    java.net.InetAddress address(){return address;}
    boolean loopback(){return address.isLoopbackAddress();}
    static java.net.InetAddress numericAddress(String host) {
        if(host==null || host.length()<7 || host.length()>15) return null;
        String[] parts=host.split("\\.",-1);
        if(parts.length!=4) return null;
        byte[] raw=new byte[4];
        for(int i=0;i<4;i++) {
            String part=parts[i];
            if(!part.matches("0|[1-9][0-9]{0,2}")) return null;
            int n=Integer.parseInt(part);
            if(n>255) return null;
            raw[i]=(byte)n;
        }
        int first=raw[0]&255,second=raw[1]&255,last=raw[3]&255;
        boolean privateV4=first==10 || (first==172 && second>=16 && second<=31) ||
            (first==192 && second==168);
        if(!"127.0.0.1".equals(host) && (!privateV4 || last==0 || last==255)) return null;
        try { return java.net.InetAddress.getByAddress(raw); }
        catch(java.net.UnknownHostException impossible) { return null; }
    }
    /** Conservative directly attached unicast host, not own/network/broadcast.
     * /31 and /32 links intentionally excluded for this LAN-only candidate. */
    static boolean onLinkHost(java.net.InetAddress target,java.net.InetAddress local,int prefix) {
        if(target==null || local==null || prefix<1 || prefix>30) return false;
        byte[] a=target.getAddress(),b=local.getAddress();
        if(a.length!=4 || b.length!=4) return false;
        long x=0,y=0;
        for(int i=0;i<4;i++) { x=(x<<8)|(a[i]&255); y=(y<<8)|(b[i]&255); }
        long mask=(0xffffffffL<<(32-prefix))&0xffffffffL;
        long network=y&mask,broadcast=network|(~mask&0xffffffffL);
        return (x&mask)==network && x!=y && x!=network && x!=broadcast;
    }
    static boolean lanHost(String host) {
        var a=numericAddress(host);
        return a!=null && !a.isLoopbackAddress();
    }
    boolean matches(java.net.InetSocketAddress target,int port) {
        return target!=null && target.getPort()==port && host.equals(target.getHostString()) &&
            (target.isUnresolved() || address.equals(target.getAddress()));
    }
    static boolean component(String s) {
        if(s==null || s.isEmpty() || s.length()>255 || s.equals(".") || s.equals("..") ||
            s.endsWith(".") || s.endsWith(" ") || s.startsWith(" ") ||
            !s.matches("[A-Za-z0-9_. -]+")) return false;
        String stem=s.split("\\.",2)[0].toUpperCase(Locale.ROOT);
        return !stem.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]");
    }
    static boolean literal(String path) {
        if(path==null || path.length()>4096) return false;
        if(path.isEmpty()) return true;
        String[] parts=path.split("\\\\",-1);
        if(parts.length>32) return false;
        for(String part:parts) if(!component(part)) return false;
        return true;
    }
    boolean pathAllowed(String path,boolean directory) {
        if(!literal(path)) return false;
        if(path.equals(root)) return directory;
        if(root.isEmpty()) return !path.isEmpty();
        if(path.startsWith(root+"\\")) return true;
        return directory && (path.isEmpty() || root.startsWith(path+"\\"));
    }
    private static int u16(byte[] a,int i){return (a[i]&255)|((a[i+1]&255)<<8);}
    private static long u32(byte[] a,int i){return (long)u16(a,i)|((long)u16(a,i+2)<<16);}
    private static long i64(byte[] a,int i){return u32(a,i)|(u32(a,i+4)<<32);}
    private static IOException denied(){return new IOException("SMB scoped request rejected");}
    private static String name(byte[] a,int offset,int length) throws IOException {
        if(offset<64 || length<0 || (length&1)!=0 || length>8192 ||
            offset>a.length || length>a.length-offset) throw denied();
        try {
            return StandardCharsets.UTF_16LE.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(a,offset,length)).toString();
        } catch(java.nio.charset.CharacterCodingException failure){throw denied();}
    }
    synchronized void verify(byte[] a,boolean incoming) throws IOException {
        if(failed) throw denied();
        try { inspect(a,incoming); }
        catch(IOException | RuntimeException failure){failed=true;throw denied();}
    }
    private void inspect(byte[] a,boolean incoming) throws IOException {
        if(a.length<64 || (u32(a,16)&0x6)!=0) throw denied(); // no async/related operations
        int command=u16(a,12);
        long headerTree=u32(a,36);
        if(command==3) {
            if(!incoming) {
                if(attempted || headerTree!=0 || a.length<72 || u16(a,64)!=9 ||
                    u16(a,66)!=0 || u16(a,68)!=72 ||
                    a.length!=72+u16(a,70) || !unc.equals(name(a,72,u16(a,70)))) throw denied();
                attempted=true; pending=true; message=i64(a,24);
            } else {
                if(!pending || i64(a,24)!=message || u32(a,8)!=0 ||
                    headerTree==0 || a.length<80 || u16(a,64)!=16 || a[66]!=1 ||
                    (u32(a,68)&3)!=0 || (u32(a,72)&8)!=0) throw denied(); // disk, no DFS flags/capability
                tree=headerTree; pending=false;
            }
            return;
        }
        if(command==2 || command==13) {
            if(headerTree!=0) throw denied();
            return;
        }
        if(tree==0 || pending || headerTree!=tree) throw denied();
        if(!incoming && command==5) {
            if(a.length<120 || u16(a,64)!=57 || a[66]!=0 || a[67]!=0 ||
                u32(a,68)!=1 || i64(a,72)!=0 || i64(a,80)!=0 ||
                u32(a,88)!=READ_ACCESS || u32(a,92)!=0 || u32(a,96)!=1 ||
                u32(a,100)!=1 || u16(a,108)!=120 ||
                u32(a,112)!=0 || u32(a,116)!=0) throw denied();
            long options=u32(a,104);
            boolean directory=options==(NO_FOLLOW|1);
            if(!directory && options!=(NO_FOLLOW|0x40)) throw denied();
            int length=u16(a,110);
            if(a.length!=120+(length==0?1:length) ||
                (length==0 && a[120]!=0) ||
                !pathAllowed(name(a,120,length),directory)) throw denied();
        }
    }
}
