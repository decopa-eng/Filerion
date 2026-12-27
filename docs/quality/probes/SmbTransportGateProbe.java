import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** No server or credential. Exercise the exact carrier's admission code. */
public final class SmbTransportGateProbe {
    private static final long SESSION=0x0102030405060708L;
    private interface Action { void run() throws IOException; }
    private static void denied(Action action) throws IOException {
        try { action.run(); throw new AssertionError("Unexpected admission"); }
        catch(IOException expected) {}
    }
    private static byte[] plain(int command,boolean response) {
        byte[] bytes=new byte[64];
        var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{(byte)0xfe,'S','M','B'});
        b.putShort(4,(short)64); b.putShort(12,(short)command);
        b.putInt(16,response?9:8); // signed flag, deliberately not encrypted
        return bytes;
    }
    private static byte[] transform(long id) {
        byte[] bytes=new byte[116];
        var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{(byte)0xfd,'S','M','B'});
        b.putInt(36,64); b.putShort(42,(short)1); b.putLong(44,id);
        return bytes;
    }
    private static void admission() throws Exception {
        var gate=new SmbEncryptedTransportCandidate.Gate();
        gate.check(plain(0,false),false); gate.check(plain(1,true),true);
        gate.seal(SESSION);
        gate.check(transform(SESSION),false); gate.check(transform(SESSION),true);
        denied(()->gate.check(plain(8,true),true));
        denied(()->gate.check(transform(SESSION),true));
        var other=new SmbEncryptedTransportCandidate.Gate();
        other.seal(SESSION);
        denied(()->other.check(transform(SESSION+1),true));
        var pre=new SmbEncryptedTransportCandidate.Gate();
        denied(()->pre.check(plain(3,false),false));
        var compound=new SmbEncryptedTransportCandidate.Gate();
        byte[] bad=plain(1,true); bad[20]=64;
        denied(()->compound.check(bad,true));
        System.out.println("SMB_GATE authenticated_transform_only passed");
    }
    private static void bounds() throws Exception {
        byte[] frame=transform(SESSION);
        var output=new ByteArrayOutputStream();
        output.write(new byte[]{0,0,0,(byte)frame.length}); output.write(frame);
        if(!java.util.Arrays.equals(frame,SmbEncryptedTransportCandidate.readFrame(
            new ByteArrayInputStream(output.toByteArray())))) throw new AssertionError("Frame mismatch");
        denied(()->SmbEncryptedTransportCandidate.readFrame(new ByteArrayInputStream(new byte[]{0,16,0,1})));
        denied(()->SmbEncryptedTransportCandidate.readFrame(new ByteArrayInputStream(new byte[]{1,0,0,64})));
        denied(()->SmbEncryptedTransportCandidate.readFrame(new ByteArrayInputStream(new byte[]{0,0,0,64,0})));
        new SmbEncryptedTransportCandidate(1445).config();
        System.out.println("SMB_GATE bounded_direct_tcp_and_config passed");
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=0) throw new AssertionError("Unexpected arguments");
        admission(); bounds();
        System.out.println("SMB_GATE_RESULT 2/2");
    }
}
