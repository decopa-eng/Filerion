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
        var config=new SmbEncryptedTransportCandidate(1445).config();
        var methods=config.getSupportedAuthenticators();
        if(methods.size()!=1 || !(methods.get(0) instanceof com.hierynomus.smbj.auth.NtlmAuthenticator.Factory))
            throw new AssertionError("Unexpected authenticator");
        // The pinned SMBJ subscribes these three classes to its event bus.
        // No expression-language predicates or filter instantiation in these
        // handlers; the Android package measurement must retain reflection.
        int handlerCount=0;
        for(Class<?> type:new Class<?>[]{com.hierynomus.smbj.SMBClient.class,
            com.hierynomus.smbj.connection.Connection.class,com.hierynomus.smbj.session.Session.class}) {
            for(var method:type.getDeclaredMethods()) {
                var handler=method.getAnnotation(net.engio.mbassy.listener.Handler.class);
                if(handler==null) continue;
                if(!handler.condition().isEmpty() || handler.filters().length!=0 ||
                    method.getParameterCount()!=1 || !handler.enabled() ||
                    handler.delivery()!=net.engio.mbassy.listener.Invoke.Synchronously ||
                    handler.invocation()!=net.engio.mbassy.dispatch.ReflectiveHandlerInvocation.class)
                    throw new AssertionError("Unsupported event handler");
                handlerCount++;
            }
        }
        if(handlerCount!=3) throw new AssertionError("Event handler inventory changed");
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
    private static byte[] treeRequest(String share) {
        byte[] name=("\\\\127.0.0.1\\"+share).getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        byte[] a=java.util.Arrays.copyOf(plain(3,false),72+name.length);
        var b=ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(40,SESSION); b.putLong(24,17); b.putShort(64,(short)9);
        b.putShort(68,(short)72); b.putShort(70,(short)name.length);
        System.arraycopy(name,0,a,72,name.length);
        return a;
    }
    private static byte[] treeReply() {
        byte[] a=java.util.Arrays.copyOf(plain(3,true),80);
        var b=ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(40,SESSION); b.putLong(24,17); b.putInt(36,7);
        b.putShort(64,(short)16); a[66]=1;
        return a;
    }
    private static SmbReadScopeCandidate boundScope() throws Exception {
        var scope=new SmbReadScopeCandidate("Documents","files");
        scope.verify(treeRequest("Documents"),false);
        scope.verify(treeReply(),true);
        return scope;
    }
    private static byte[] create(String path,boolean directory) {
        byte[] name=path.getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        byte[] a=java.util.Arrays.copyOf(plain(5,false),120+Math.max(1,name.length));
        var b=ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(40,SESSION); b.putInt(36,7);
        b.putShort(64,(short)57); b.putInt(68,1);
        b.putInt(88,0x81); b.putInt(96,1); b.putInt(100,1);
        b.putInt(104,0x200000|(directory?1:0x40));
        b.putShort(108,(short)120); b.putShort(110,(short)name.length);
        System.arraycopy(name,0,a,120,name.length);
        return a;
    }
    private static void scopedCreate() throws Exception {
        var scope=boundScope();
        scope.verify(create("",true),false);
        scope.verify(create("files",true),false);
        scope.verify(create("files\\payload.txt",false),false);
        for(int offset:new int[]{88,100,104,116}) {
            var isolated=boundScope();
            byte[] unsafe=create("files\\payload.txt",false);
            unsafe[offset]^=2;
            denied(()->isolated.verify(unsafe,false));
            denied(()->isolated.verify(create("files\\payload.txt",false),false));
        }
        for(String path:new String[]{"outside.txt","files\\..\\payload.txt","files\\link:stream"}) {
            var isolated=boundScope();
            denied(()->isolated.verify(create(path,false),false));
        }
        var other=new SmbReadScopeCandidate("Documents","files");
        denied(()->other.verify(treeRequest("Other"),false));
        var reused=boundScope();
        denied(()->reused.verify(treeRequest("Documents"),false));
        var wrongTree=boundScope();
        byte[] wrong=create("files\\payload.txt",false); wrong[36]=8;
        denied(()->wrongTree.verify(wrong,false));
        System.out.println("SMB_GATE exact_share_read_only_create passed");
    }
    private static void cryptographicGate() throws Exception {
        var config=new SmbEncryptedTransportCandidate(1445).config();
        var key=new javax.crypto.spec.SecretKeySpec(new byte[16],"AES");
        var crypto=new SmbEncryptedTransportCandidate.Crypto(config,
            com.hierynomus.mssmb2.SMB3EncryptionCipher.AES_128_GCM,SESSION,key,key,boundScope());
        byte[] valid=plain(8,true);
        ByteBuffer.wrap(valid).order(ByteOrder.LITTLE_ENDIAN).putLong(40,SESSION).putInt(36,7);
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
        ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN).putLong(40,SESSION).putInt(36,7);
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
            var bound=new java.util.concurrent.atomic.AtomicBoolean(false);
            var factory=new SmbEncryptedTransportCandidate(listener.getLocalPort(),stop::get,
                new SmbReadScopeCandidate("Documents",""),socket->{
                    if(socket.isConnected() || socket.isClosed() || !bound.compareAndSet(false,true))
                        throw new IOException("Binding order");
                });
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
                if(!bound.get() || !eof.get(3,java.util.concurrent.TimeUnit.SECONDS) || received.get())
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

    private static void lanScope() throws Exception {
        for(String host:new String[]{"10.1.2.3","172.16.1.2","172.31.255.1","192.168.1.10"}) {
            if(!SmbReadScopeCandidate.lanHost(host)) throw new AssertionError("Private address rejected");
        }
        for(String host:new String[]{"127.0.0.1","127.0.0.2","169.254.1.1","172.15.1.2",
            "172.32.1.2","8.8.8.8","192.168.1.0","192.168.1.255","192.168.01.10","host.local","::1"}) {
            if(SmbReadScopeCandidate.lanHost(host)) throw new AssertionError("Unapproved address");
        }
        var scope=new SmbReadScopeCandidate("192.168.1.10","Documents","files");
        var own=SmbReadScopeCandidate.numericAddress("192.168.1.9");
        if(!SmbReadScopeCandidate.onLinkHost(scope.address(),own,24) ||
            SmbReadScopeCandidate.onLinkHost(SmbReadScopeCandidate.numericAddress("192.168.1.18"),own,28) ||
            SmbReadScopeCandidate.onLinkHost(own,own,24) ||
            SmbReadScopeCandidate.onLinkHost(SmbReadScopeCandidate.numericAddress("192.168.1.15"),own,28) ||
            SmbReadScopeCandidate.onLinkHost(scope.address(),own,31))
            throw new AssertionError("On-link prefix admission");
        try {
            new SmbEncryptedTransportCandidate(445,()->false,scope);
            throw new AssertionError("Unbound LAN socket");
        } catch(IllegalArgumentException expected) {}
        if(!scope.matches(java.net.InetSocketAddress.createUnresolved("192.168.1.10",445),445) ||
            scope.matches(java.net.InetSocketAddress.createUnresolved("192.168.1.11",445),445) ||
            scope.matches(java.net.InetSocketAddress.createUnresolved("192.168.1.10",1445),445))
            throw new AssertionError("Target binding");
        byte[] name="\\\\192.168.1.10\\Documents".getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        byte[] request=java.util.Arrays.copyOf(treeRequest("Documents"),72+name.length);
        ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN).putShort(70,(short)name.length);
        System.arraycopy(name,0,request,72,name.length);
        scope.verify(request,false); scope.verify(treeReply(),true);
        scope.verify(create("files\\payload.txt",false),false);
        var wrong=new SmbReadScopeCandidate("192.168.1.11","Documents","files");
        denied(()->wrong.verify(request,false));
        try {
            new SmbEncryptedTransportCandidate(1445,()->false,
                new SmbReadScopeCandidate("192.168.1.10","Documents",""));
            throw new AssertionError("Unexpected LAN port");
        } catch(IllegalArgumentException expected) {}
        System.out.println("SMB_GATE exact_private_ipv4_and_unc passed");
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=0) throw new AssertionError("Unexpected arguments");
        admission(); bounds(); cryptographicGate(); cancellation(); scopedCreate(); lanScope();
        System.out.println("SMB_GATE_RESULT 6/6");
    }
}
