package com.ncm2audio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * 解析 .ncm 头部并 decrypt 音频流。
 *
 * 文件结构（偏移为字节）：
 *   0    8   magic "CTENFDAM"
 *   8    2   固定字段（不校验）
 *   10   4   音频密钥密文长度，小端
 *   14   N   密钥密文：逐字节 XOR 0x64 → AES-128-ECB 解密 → 去填充 → 去掉 17 字节前缀
 *       4   元数据密文长度，小端
 *       M   元数据：XOR 0x63 → 去掉 "163 key(Don't modify):" → Base64 → AES-128-ECB → 去掉 "music:"
 *       4   封面 CRC32（不校验）
 *       5   保留
 *       4   封面长度，小端
 *       P   封面原始图片字节
 *       余   音频：与 256 字节密钥流循环异或
 */
public final class NcmHeader {

    private static final byte[] CORE_KEY = hex("687A4852416D736F356B496E62617857"); // hzHRAmso5kInbaxW
    private static final byte[] META_KEY = hex("2331346C6A6B5F215C5D2630553C2728"); // #14ljk_!\]&0U<'(
    private static final byte[] META_PREFIX = ascii("163 key(Don't modify):");
    private static final int KEY_PREFIX_LEN = 17;   // "neteasecloudmusic"
    private static final int META_JSON_PREFIX = 6;  // "music:"
    private static final int MAGIC_LEN = 8;

    public Map<String, Object> meta = Collections.emptyMap();
    public byte[] cover;
    public String coverExt = "jpg";
    public String format;          // "flac" / "mp3" / "ogg" / "m4a" / null
    private InputStream audio;     // 已就绪、已解密的音频流
    private byte[] prefix = new byte[0];

    private NcmHeader() {
    }

    /** 音频流（含被 peek 过的那几个字节）。 */
    public InputStream audioStream() {
        return new SequenceInputStream(new ByteArrayInputStream(prefix), audio);
    }

    public boolean isNcm() {
        return format != null;
    }

    /** 从文件开头顺序读取并解析。返回后音频流位于音频数据起始处。 */
    public static NcmHeader read(InputStream in) throws IOException {
        NcmHeader h = new NcmHeader();

        byte[] magic = new byte[MAGIC_LEN];
        readFully(in, magic, 0, MAGIC_LEN);
        if (!java.util.Arrays.equals(magic, ascii("CTENFDAM"))) {
            throw new IOException("不是 .ncm 文件（文件头不匹配）");
        }
        skipFully(in, 2);                       // 8..9

        int keyLen = readIntLE(in);
        if (keyLen <= 0 || keyLen > 4096) {
            throw new IOException("音频密钥长度异常：" + keyLen);
        }
        byte[] keyCipher = new byte[keyLen];
        readFully(in, keyCipher, 0, keyLen);
        xorInPlace(keyCipher, (byte) 0x64);
        byte[] keyPlain = unpad(aesEcbDecrypt(CORE_KEY, keyCipher));
        if (keyPlain.length <= KEY_PREFIX_LEN) {
            throw new IOException("音频密钥解密失败");
        }
        byte[] audioKey = new byte[keyPlain.length - KEY_PREFIX_LEN];
        System.arraycopy(keyPlain, KEY_PREFIX_LEN, audioKey, 0, audioKey.length);

        int metaLen = readIntLE(in);
        if (metaLen < 0) {
            throw new IOException("元数据长度异常");
        }
        byte[] metaCipher = new byte[metaLen];
        if (metaLen > 0) {
            readFully(in, metaCipher, 0, metaLen);
            h.meta = parseMeta(metaCipher);
        }

        skipFully(in, 4);                       // CRC32
        skipFully(in, 5);                       // 保留
        int coverLen = readIntLE(in);
        if (coverLen < 0 || coverLen > (64 << 20)) {
            throw new IOException("封面长度异常：" + coverLen);
        }
        if (coverLen > 0) {
            h.cover = new byte[coverLen];
            readFully(in, h.cover, 0, coverLen);
            h.coverExt = guessImageExt(h.cover);
        }

        h.audio = new XorStream(in, buildKeystream(audioKey));

        // 先嗅探格式，再交给调用方
        byte[] head = new byte[8];
        int n = readUpTo(h.audio, head, 8);
        if (n < 4) {
            throw new IOException("没有音频数据（文件可能被截断）");
        }
        h.prefix = new byte[n];
        System.arraycopy(head, 0, h.prefix, 0, n);
        h.format = sniff(h.prefix);
        return h;
    }

    // ── 元数据 ──
    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseMeta(byte[] cipher) {
        try {
            xorInPlace(cipher, (byte) 0x63);
            int off = META_PREFIX.length;
            if (cipher.length <= off) {
                return Collections.emptyMap();
            }
            byte[] b64 = new byte[cipher.length - off];
            System.arraycopy(cipher, off, b64, 0, b64.length);
            byte[] raw = Base64.getDecoder().decode(b64);
            byte[] plain = unpad(aesEcbDecrypt(META_KEY, raw));
            if (plain.length <= META_JSON_PREFIX) {
                return Collections.emptyMap();
            }
            String json = new String(plain, META_JSON_PREFIX, plain.length - META_JSON_PREFIX, "UTF-8");
            Object o = Json.parse(json);
            return o instanceof Map ? (Map<String, Object>) o : Collections.<String, Object>emptyMap();
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    // ── 密钥流 ──
    static byte[] buildKeystream(byte[] key) throws IOException {
        int[] box = new int[256];
        for (int i = 0; i < 256; i++) {
            box[i] = i;
        }
        int klen = key.length;
        if (klen == 0) {
            throw new IOException("音频密钥为空");
        }
        int last = 0, ki = 0;
        for (int i = 0; i < 256; i++) {
            int swap = box[i];
            int c = (swap + last + (key[ki] & 0xFF)) & 0xFF;
            ki++;
            if (ki >= klen) {
                ki = 0;
            }
            box[i] = box[c];
            box[c] = swap;
            last = c;
        }
        byte[] ks = new byte[256];
        for (int j = 0; j < 256; j++) {
            int bj = box[j];
            int inner = box[(bj + j) & 0xFF];
            ks[j] = (byte) box[(bj + inner) & 0xFF];
        }
        return ks;
    }

    /** 音频 XOR 流：第 n 个字节异或 rot[n & 0xFF]，rot[j] = ks[(j + 1) & 0xFF]。 */
    private static final class XorStream extends InputStream {
        private final InputStream in;
        private final byte[] rot;
        private long pos;

        XorStream(InputStream in, byte[] ks) {
            this.in = in;
            this.rot = new byte[256];
            for (int j = 0; j < 256; j++) {
                rot[j] = ks[(j + 1) & 0xFF];
            }
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b < 0) {
                return -1;
            }
            int v = (b ^ rot[(int) (pos & 0xFF)]) & 0xFF;
            pos++;
            return v;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n <= 0) {
                return n;
            }
            for (int k = 0; k < n; k++) {
                b[off + k] ^= rot[(int) ((pos + k) & 0xFF)];
            }
            pos += n;
            return n;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    // ── 工具 ──
    static byte[] aesEcbDecrypt(byte[] key, byte[] data) throws IOException {
        if (data.length % 16 != 0) {
            throw new IOException("密文长度不是 16 的整数倍");
        }
        try {
            Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"));
            return c.doFinal(data);
        } catch (Exception e) {
            throw new IOException("AES 解密失败：" + e.getMessage());
        }
    }

    static byte[] unpad(byte[] b) {
        if (b.length == 0) {
            return b;
        }
        int n = b[b.length - 1] & 0xFF;
        if (n < 1 || n > 16 || n > b.length) {
            return b;
        }
        byte[] out = new byte[b.length - n];
        System.arraycopy(b, 0, out, 0, out.length);
        return out;
    }

    static void xorInPlace(byte[] b, byte v) {
        for (int i = 0; i < b.length; i++) {
            b[i] ^= v;
        }
    }

    static int readIntLE(InputStream in) throws IOException {
        int b0 = in.read(), b1 = in.read(), b2 = in.read(), b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) {
            throw new IOException("文件意外结束");
        }
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    static void readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = in.read(b, off + done, len - done);
            if (n < 0) {
                throw new IOException("文件意外结束");
            }
            done += n;
        }
    }

    static int readUpTo(InputStream in, byte[] b, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = in.read(b, done, len - done);
            if (n < 0) {
                break;
            }
            done += n;
        }
        return done;
    }

    static void skipFully(InputStream in, long n) throws IOException {
        long done = 0;
        while (done < n) {
            long skipped = in.skip(n - done);
            if (skipped <= 0) {
                if (in.read() < 0) {
                    throw new IOException("文件意外结束");
                }
                skipped = 1;
            }
            done += skipped;
        }
    }

    static String sniff(byte[] b) {
        if (b.length >= 4 && b[0] == 'f' && b[1] == 'L' && b[2] == 'a' && b[3] == 'C') {
            return "flac";
        }
        if (b.length >= 3 && b[0] == 'I' && b[1] == 'D' && b[2] == '3') {
            return "mp3";
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0) {
            return "mp3";
        }
        if (b.length >= 4 && b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S') {
            return "ogg";
        }
        if (b.length >= 8 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            return "m4a";
        }
        return null;
    }

    static String guessImageExt(byte[] c) {
        if (c.length >= 3 && (c[0] & 0xFF) == 0xFF && (c[1] & 0xFF) == 0xD8) {
            return "jpg";
        }
        if (c.length >= 8 && (c[0] & 0xFF) == 0x89 && c[1] == 'P' && c[2] == 'N' && c[3] == 'G') {
            return "png";
        }
        if (c.length >= 4 && c[0] == 'G' && c[1] == 'I' && c[2] == 'F') {
            return "gif";
        }
        return "jpg";
    }

    static byte[] hex(String s) {
        int n = s.length() / 2;
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    static byte[] ascii(String s) {
        try {
            return s.getBytes("ISO-8859-1");
        } catch (Exception e) {
            return s.getBytes();
        }
    }

    /** 从元数据里取艺术家名，多个用 ", " 连接。 */
    public String artists() {
        Object o = meta.get("artist");
        if (!(o instanceof List)) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (Object item : (List<?>) o) {
            String name = null;
            if (item instanceof List && !((List<?>) item).isEmpty()) {
                Object first = ((List<?>) item).get(0);
                name = first == null ? null : String.valueOf(first);
            } else if (item instanceof String) {
                name = (String) item;
            }
            if (name != null && name.length() > 0) {
                if (b.length() > 0) {
                    b.append(", ");
                }
                b.append(name);
            }
        }
        return b.toString();
    }

    public String title() {
        Object o = meta.get("musicName");
        return o == null ? "" : String.valueOf(o);
    }

    public String album() {
        Object o = meta.get("album");
        return o == null ? "" : String.valueOf(o);
    }

    public String comment() {
        Object o = meta.get("alias");
        if (!(o instanceof List) || ((List<?>) o).isEmpty()) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (Object x : (List<?>) o) {
            if (b.length() > 0) {
                b.append("; ");
            }
            b.append(String.valueOf(x));
        }
        return b.toString();
    }

    public long durationMs() {
        Object o = meta.get("duration");
        return o instanceof Number ? ((Number) o).longValue() : 0L;
    }

    public double gain() {
        Object o = meta.get("gain");
        return o instanceof Number ? ((Number) o).doubleValue() : Double.NaN;
    }

    static ByteArrayOutputStream readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0, n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            total += n;
            if (limit > 0 && total > limit) {
                break;
            }
        }
        return bo;
    }
}
