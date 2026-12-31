package com.ncm2audio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 给 MP3 重写一个干净的 ID3v2.4 标签（标题/艺术家/专辑/封面），音频帧原样透传。
 * 原有的 ID3v2 标签会被丢弃替换，避免出现两个标签互相覆盖。
 */
final class Mp3Tagger {

    private Mp3Tagger() {
    }

    static void write(InputStream in, OutputStream out, NcmHeader h,
                      boolean wantCover, boolean wantTags) throws IOException {

        byte[] head = new byte[3];
        int got = readUpTo(in, head, 3);
        byte[] pending = new byte[got];
        System.arraycopy(head, 0, pending, 0, got);

        boolean hadId3 = got == 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3';

        if (hadId3) {
            int ver = readByte(in);
            int rev = readByte(in);
            int flags = readByte(in);
            int size = readSyncSafe(in);
            long skip = size + ((flags & 0x10) != 0 ? 10 : 0);
            NcmHeader.skipFully(in, skip);
            pending = new byte[0];
            // ver/rev 只用于兼容性判断，这里不区分
            if (ver != 3 && ver != 4) {
                // 老版本标签也照样替换
            }
            if (rev < 0) {
                throw new IOException("标签损坏");
            }
        }

        byte[] tag = buildTag(h, wantCover, wantTags);
        out.write(tag);
        out.write(pending);

        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        out.flush();
    }

    private static byte[] buildTag(NcmHeader h, boolean wantCover, boolean wantTags) throws IOException {
        List<byte[]> frames = new ArrayList<byte[]>();

        if (wantTags) {
            if (notEmpty(h.title())) {
                frames.add(frame("TIT2", textPayload(h.title())));
            }
            if (notEmpty(h.artists())) {
                frames.add(frame("TPE1", textPayload(h.artists())));
            }
            if (notEmpty(h.album())) {
                frames.add(frame("TALB", textPayload(h.album())));
            }
            Object id = h.meta.get("musicId");
            if (id instanceof Number) {
                frames.add(frame("TXXX", txxxPayload("NETEASE_TRACK_ID", String.valueOf(((Number) id).longValue()))));
            }
            double g = h.gain();
            if (!Double.isNaN(g)) {
                frames.add(frame("TXXX", txxxPayload("REPLAYGAIN_TRACK_GAIN",
                        String.format(java.util.Locale.US, "%.2f dB", g))));
            }
        }
        if (wantCover && h.cover != null && h.cover.length > 0) {
            frames.add(frame("APIC", apicPayload(h)));
        }

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] f : frames) {
            body.write(f);
        }
        byte[] framesBytes = body.toByteArray();

        ByteArrayOutputStream tag = new ByteArrayOutputStream();
        tag.write('I');
        tag.write('D');
        tag.write('3');
        tag.write(4);                       // v2.4
        tag.write(0);                       // revision
        tag.write(0);                       // flags
        writeSyncSafe(tag, framesBytes.length);
        tag.write(framesBytes);
        return tag.toByteArray();
    }

    /** 一帧：4 字节 ID + 4 字节同步安全长度 + 2 字节标志 + 数据。 */
    private static byte[] frame(String id, byte[] payload) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(id.getBytes("ISO-8859-1"));
        writeSyncSafe(o, payload.length);
        o.write(0);
        o.write(0);
        o.write(payload);
        return o.toByteArray();
    }

    /** 文本帧：编码字节 0x03（UTF-8）+ 文本。 */
    private static byte[] textPayload(String s) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(3);
        o.write(s.getBytes("UTF-8"));
        return o.toByteArray();
    }

    /** TXXX：编码 + 描述 + 0 + 值。 */
    private static byte[] txxxPayload(String desc, String value) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(3);
        o.write(desc.getBytes("UTF-8"));
        o.write(0);
        o.write(value.getBytes("UTF-8"));
        return o.toByteArray();
    }

    /** APIC：编码 + MIME + 0 + 图片类型 + 描述 + 0 + 图片数据。 */
    private static byte[] apicPayload(NcmHeader h) throws IOException {
        String mime = "image/jpeg";
        if ("png".equals(h.coverExt)) {
            mime = "image/png";
        } else if ("gif".equals(h.coverExt)) {
            mime = "image/gif";
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0);                                  // ISO-8859-1
        o.write(mime.getBytes("ISO-8859-1"));
        o.write(0);
        o.write(3);                                  // 封面（正面）
        o.write(0);                                  // 空描述
        o.write(h.cover);
        return o.toByteArray();
    }

    private static boolean notEmpty(String s) {
        return s != null && s.length() > 0;
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) {
            throw new IOException("文件意外结束");
        }
        return b;
    }

    private static int readUpTo(InputStream in, byte[] b, int len) throws IOException {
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

    /** ID3 的同步安全整数：每字节只用低 7 位。 */
    private static int readSyncSafe(InputStream in) throws IOException {
        int v = 0;
        for (int i = 0; i < 4; i++) {
            v = (v << 7) | (readByte(in) & 0x7F);
        }
        return v;
    }

    private static void writeSyncSafe(ByteArrayOutputStream o, int v) {
        o.write((v >> 21) & 0x7F);
        o.write((v >> 14) & 0x7F);
        o.write((v >> 7) & 0x7F);
        o.write(v & 0x7F);
    }
}
