import com.google.crypto.tink.AccessesPartialKey;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingKey;
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingParameters;
import com.google.crypto.tink.streamingaead.StreamingAeadConfig;
import com.google.crypto.tink.util.SecretBytes;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;

/** Synthetic fixture only. No real files, Android runtime, key persistence or product format. */
public final class VaultStreamingProbe {
    static final int BUFFER = 64 * 1024;
    static final long LARGE = 64L * 1024 * 1024;
    static void require(boolean ok) { if (!ok) throw new AssertionError("Fixture failed"); }

    @AccessesPartialKey
    static StreamingAead primitive(int segment, byte[] key) throws GeneralSecurityException {
        var parameters = AesGcmHkdfStreamingParameters.builder()
            .setKeySizeBytes(32).setDerivedAesGcmKeySizeBytes(16)
            .setHkdfHashType(AesGcmHkdfStreamingParameters.HashType.SHA256)
            .setCiphertextSegmentSizeBytes(segment).build();
        var raw = AesGcmHkdfStreamingKey.create(parameters,
            SecretBytes.copyFrom(key, InsecureSecretKeyAccess.get()));
        var handle = KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.importKey(raw).withRandomId().makePrimary()).build();
        return handle.getPrimitive(RegistryConfiguration.get(), StreamingAead.class);
    }

    // Fixed-width synthetic object context, not a frozen on-disk format.
    static byte[] aad(long object, long length) {
        return ByteBuffer.allocate(4 + 8 + 8 + 8 + 8)
            .putInt(0x464C524F).putLong(7).putLong(1).putLong(object).putLong(length).array();
    }

    static byte[] encrypt(StreamingAead p, Path target, long length, byte[] context) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[BUFFER];
        try {
            try (OutputStream sink = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                 OutputStream out = p.newEncryptingStream(sink, context)) {
                for (long position = 0; position < length;) {
                    int n = (int)Math.min(buffer.length, length - position);
                    for (int i = 0; i < n; i++) buffer[i] = (byte)((position+i)*31L + ((position+i)>>>12));
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                    position += n;
                }
            }
            return digest.digest();
        } finally { Arrays.fill(buffer, (byte)0); }
    }

    // Consume authenticated plaintext to final EOF, check exact expected count,
    // return only digest. Never write any plaintext to disk or expose a prefix.
    static byte[] verify(StreamingAead p, Path source, long length, byte[] context) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[BUFFER];
        long count = 0;
        try {
            try (InputStream raw = Files.newInputStream(source);
                 InputStream in = p.newDecryptingStream(raw, context)) {
                for (;;) {
                    int requested = (int)Math.min(buffer.length, length - count + 1);
                    int n = in.read(buffer, 0, requested);
                    if (n == -1) break;
                    if (n <= 0 || n > requested || n > length-count) throw new IOException("Invalid length");
                    digest.update(buffer, 0, n);
                    count += n;
                }
            }
            if (count != length) throw new IOException("Incomplete stream");
            return digest.digest();
        } finally { Arrays.fill(buffer, (byte)0); }
    }

    static void rejected(StreamingAead p, Path path, long size, byte[] context) throws Exception {
        try {
            verify(p, path, size, context);
        } catch (IOException | GeneralSecurityException expected) {
            return;
        }
        throw new AssertionError("Accepted invalid stream");
    }

    static void flip(Path file, long position) throws IOException {
        try (RandomAccessFile io = new RandomAccessFile(file.toFile(), "rw")) {
            io.seek(position);
            int b = io.read();
            if (b < 0) throw new EOFException();
            io.seek(position);
            io.write(b ^ 1);
        }
    }

    public static void main(String[] args) throws Exception {
        int segment = Integer.parseInt(args[0]);
        require(segment == 4096 || segment == 1048576);
        Path dir = Path.of(args[1]);
        StreamingAeadConfig.register();
        byte[] key = new byte[32], wrongKey = new byte[32];
        SecureRandom random = new SecureRandom();
        random.nextBytes(key); random.nextBytes(wrongKey);
        StreamingAead encryptor, reader, wrong;
        try {
            encryptor = primitive(segment, key);
            reader = primitive(segment, key); // independent key import
            wrong = primitive(segment, wrongKey);
        } finally { Arrays.fill(key, (byte)0); Arrays.fill(wrongKey, (byte)0); }
        Path empty = dir.resolve("empty"), large = dir.resolve("large"), small = dir.resolve("small");
        require(MessageDigest.isEqual(encrypt(encryptor, empty, 0, aad(1, 0)), verify(reader, empty, 0, aad(1, 0))));
        flip(empty, Files.size(empty)-1);
        rejected(reader, empty, 0, aad(1, 0)); // authenticate even empty final segment
        long begin = System.nanoTime();
        byte[] expected = encrypt(encryptor, large, LARGE, aad(2, LARGE));
        long encrypted = System.nanoTime();
        require(MessageDigest.isEqual(expected, verify(reader, large, LARGE, aad(2, LARGE))));
        long verified = System.nanoTime();
        long cipherBytes = Files.size(large);
        long smallSize = 2L*segment + 19;
        byte[] ctx = aad(3, smallSize);
        byte[] hash = encrypt(encryptor, small, smallSize, ctx);
        require(MessageDigest.isEqual(hash, verify(reader, small, smallSize, ctx)));
        rejected(wrong, small, smallSize, ctx);
        rejected(reader, small, smallSize, aad(4, smallSize));
        rejected(reader, small, smallSize-1, ctx);
        rejected(reader, small, smallSize+1, ctx);
        flip(small, segment + 20L);
        rejected(reader, small, smallSize, ctx);
        flip(small, segment + 20L);
        long original = Files.size(small);
        try (RandomAccessFile file = new RandomAccessFile(small.toFile(), "rw")) { file.setLength(original-1); }
        rejected(reader, small, smallSize, ctx);
        // Append a byte to a fresh valid ciphertext and require failure.
        Path trailing = dir.resolve("trailing");
        encrypt(encryptor, trailing, smallSize, ctx);
        Files.write(trailing, new byte[]{1}, StandardOpenOption.APPEND);
        rejected(reader, trailing, smallSize, ctx);
        System.out.printf(java.util.Locale.ROOT,
            "VAULT_STREAM_PROFILE {\"segment_bytes\":%d,\"plaintext_bytes\":%d,\"ciphertext_bytes\":%d,\"encrypt_ms\":%d,\"verify_ms\":%d,\"max_java_heap_bytes\":%d,\"checks\":11}%n",
            segment, LARGE, cipherBytes, (encrypted-begin)/1000000L, (verified-encrypted)/1000000L,
            Runtime.getRuntime().maxMemory());
    }
}
