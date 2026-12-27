import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Synthetic authenticated frames and silent loopback TCP only; no SMB server or credentials. */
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
    private static byte[] encrypted(byte[] plaintext,javax.crypto.SecretKey key) throws Exception {
        byte[] frame=new byte[52+plaintext.length];
        var header=ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN);
        header.put(new byte[]{(byte)0xfd,'S','M','B'});
        byte[] nonce=new byte[12];
        new java.security.SecureRandom().nextBytes(nonce);
        System.arraycopy(nonce,0,frame,20,nonce.length);
        header.putInt(36,plaintext.length); header.putShort(42,(short)1); header.putLong(44,SESSION);
        var cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,key,new javax.crypto.spec.GCMParameterSpec(128,nonce));
        cipher.updateAAD(frame,20,32);
        byte[] result=cipher.doFinal(plaintext);
        System.arraycopy(result,0,frame,52,plaintext.length);
        System.arraycopy(result,plaintext.length,frame,4,16);
        return frame;
    }
    private static void cryptographicGate() throws Exception {
        var config=new SmbEncryptedTransportCandidate(1445).config();
        var key=new javax.crypto.spec.SecretKeySpec(new byte[16],"AES");
        var crypto=new SmbEncryptedTransportCandidate.Crypto(config,
            com.hierynomus.mssmb2.SMB3EncryptionCipher.AES_128_GCM,SESSION,key,key);
        byte[] valid=plain(8,true);
        ByteBuffer.wrap(valid).order(ByteOrder.LITTLE_ENDIAN).putLong(40,SESSION);
        byte[] frame=encrypted(valid,key);
        crypto.verify(frame,true);
        byte[] badTag=frame.clone(); badTag[4]^=1;
        denied(()->crypto.verify(badTag,true));
        byte[] wrongSession=valid.clone();
        ByteBuffer.wrap(wrongSession).order(ByteOrder.LITTLE_ENDIAN).putLong(40,SESSION+1);
        byte[] other=encrypted(wrongSession,key);
        denied(()->crypto.verify(other,true));
        byte[] compound=valid.clone(); compound[20]=64;
        byte[] chained=encrypted(compound,key);
        denied(()->crypto.verify(chained,true));
        byte[] compressed=valid.clone(); compressed[0]=(byte)0xfc;
        byte[] nested=encrypted(compressed,key);
        denied(()->crypto.verify(nested,true));
        byte[] write=valid.clone(); write[12]=9;
        byte[] forbidden=encrypted(write,key);
        denied(()->crypto.verify(forbidden,true));
        byte[] request=plain(8,false);
        ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN).putLong(40,SESSION);
        crypto.verify(encrypted(request,key),false);
        denied(()->crypto.verify(frame,false));
        System.out.println("SMB_GATE authenticated_plaintext_semantics passed");
    }
    private static void cancellation() throws Exception {
        var stop=new java.util.concurrent.atomic.AtomicBoolean(false);
        var received=new java.util.concurrent.atomic.AtomicBoolean(false);
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        try(var listener=new java.net.ServerSocket(0,1,java.net.InetAddress.getByAddress(new byte[]{127,0,0,1}))) {
            listener.setSoTimeout(3000);
            var eof=pool.submit(()->{
                try(var peer=listener.accept()) {
                    peer.setSoTimeout(3000);
                    return peer.getInputStream().read()==-1;
                }
            });
            var factory=new SmbEncryptedTransportCandidate(listener.getLocalPort(),stop::get);
            var config=factory.config();
            var receiver=new com.hierynomus.protocol.transport.PacketReceiver<com.hierynomus.smb.SMBPacketData<?>>() {
                @Override public void handle(com.hierynomus.smb.SMBPacketData<?> packet) { received.set(true); }
                @Override public void handleError(Throwable failure) {}
            };
            var handlers=new com.hierynomus.protocol.transport.PacketHandlers<
                com.hierynomus.smb.SMBPacketData<?>,com.hierynomus.smb.SMBPacket<?,?>>(null,receiver,null);
            var channel=factory.createTransportLayer(handlers,config);
            try {
                channel.connect(new java.net.InetSocketAddress("127.0.0.1",listener.getLocalPort()));
                stop.set(true);
                if(!eof.get(3,java.util.concurrent.TimeUnit.SECONDS) || received.get())
                    throw new AssertionError("Socket cancellation failed");
            } finally { channel.disconnect(); }
            if(channel.isConnected()) throw new AssertionError("Transport still connected");
        } finally {
            stop.set(true); pool.shutdownNow();
            if(!pool.awaitTermination(4,java.util.concurrent.TimeUnit.SECONDS))
                throw new AssertionError("Fixture cleanup");
        }
        System.out.println("SMB_GATE silent_socket_cancellation passed");
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=0) throw new AssertionError("Unexpected arguments");
        admission(); bounds(); cryptographicGate(); cancellation();
        System.out.println("SMB_GATE_RESULT 4/4");
    }
}
