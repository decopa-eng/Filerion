import java.io.*;
import java.nio.file.Path;
import java.security.*;
import java.util.*;
import java.util.jar.*;

/** Verify entry signatures without loading or executing any candidate class.
 * A valid JAR signature identifies a signing key, not an independently trusted publisher.
 */
public final class SmbBcSignatureProbe {
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("Expected one exact JAR");
        Set<String> leafFingerprints=new TreeSet<>();
        int classes=0,signed=0,unsignedOther=0;
        long total=0;
        byte[] buffer=new byte[65536];
        try(JarFile jar=new JarFile(Path.of(args[0]).toFile(),true)) {
            var entries=jar.entries();
            while(entries.hasMoreElements()) {
                JarEntry entry=entries.nextElement();
                if(entry.isDirectory()) continue;
                if(entry.getSize()<0 || entry.getSize()>16L*1024*1024) throw new IOException("Entry bound");
                long count=0;
                try(InputStream stream=jar.getInputStream(entry)) {
                    for(int n;(n=stream.read(buffer))!=-1;) {
                        if(n<=0 || (count+=n)>entry.getSize() || (total+=n)>128L*1024*1024)
                            throw new IOException("JAR expansion bound");
                    }
                }
                if(count!=entry.getSize()) throw new IOException("Entry size mismatch");
                var signers=entry.getCodeSigners();
                boolean isClass=entry.getName().endsWith(".class");
                if(isClass) classes++;
                if(signers==null || signers.length==0) {
                    if(isClass || !entry.getName().startsWith("META-INF/"))
                        throw new SecurityException("Unsigned payload");
                    unsignedOther++;
                    continue;
                }
                signed++;
                for(var signer:signers) {
                    var certs=signer.getSignerCertPath().getCertificates();
                    if(certs.isEmpty()) throw new SecurityException("Missing signing certificate");
                    leafFingerprints.add(HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(certs.get(0).getEncoded())));
                }
            }
        } finally { Arrays.fill(buffer,(byte)0); }
        if(classes==0 || signed<classes || leafFingerprints.isEmpty())
            throw new SecurityException("Missing signed class inventory");
        System.out.println("SMB_BC_SIGNATURE "+classes+" "+signed+" "+unsignedOther+" "+String.join(",",leafFingerprints));
    }
}
