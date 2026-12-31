package com.ncm2audio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 往 FLAC 里写标签（VORBIS_COMMENT）和封面（PICTURE），音频帧原样透传，一个比特都不动。
 *
 * FLAC 结构：  "fLaC" + 元数据块序列（最后一块的 header 最高位置 1）+ 音频帧
 */
final class FlacTagger {

    private static final int TYPE_STREAMINFO = 0;
    private static final int TYPE_PADDING = 1;
    private static final int TYPE_VORBIS_COMMENT = 4;
    private static final int TYPE_PICTURE = 6;
    private static final int MAX_BLOCK = 32 << 20;

    private FlacTagger() {
    }

    static void write(InputStream in, OutputStream out, NcmHeader h,
                      boolean wantCover, boolean wantTags) throws IOException {

        byte[] magic = new byte[4];
        readFully(in, magic);
        if (magic[0] != 'f' || magic[1] != 'L' || magic[2] != 'a' || magic[3] != 'C') {
            throw new IOException("不是 FLAC 数据");
        }

        // 收集原有元数据块（丢掉 PADDING / 旧 VORBIS_COMMENT / 旧 PICTURE）
        List<int[]> headers = new ArrayList<int[]>();
        List<byte[]> bodies = new ArrayList<byte[]>();

        while (true) {
            int flag = in.read();
            if (flag < 0) {
                throw new IOException("FLAC 元数据不完整");
            }
            boolean last = (flag & 0x80) != 0;
            int type = flag & 0x7F;
            int len = (readByte(in) << 16) | (readByte(in) << 8) | readByte(in);
            if (len < 0 || len > MAX_BLOCK) {
                throw new IOException("FLAC 元数据块长度异常：" + len);
            }
            byte[] body = new byte[len];
            readFully(in, body);
            if (type != TYPE_PADDING && type != TYPE_VORBIS_COMMENT && type != TYPE_PICTURE) {
                headers.add(new int[]{type, len});
                bodies.add(body);
            }
            if (last) {
                break;
            }
        }

        // 组装新的元数据块
        if (wantTags) {
            byte[] vc = buildVorbisComment(h);
            headers.add(new int[]{TYPE_VORBIS_COMMENT, vc.length});
            bodies.add(vc);
        }
        if (wantCover && h.cover != null && h.cover.length > 0) {
            byte[] pic = buildPicture(h);
            headers.add(new int[]{TYPE_PICTURE, pic.length});
            bodies.add(pic);
        }
        if (headers.isEmpty()) {   // 极端情况：至少保留 STREAMINFO
            throw new IOException("FLAC 缺少 STREAMINFO");
        }

        out.write(magic);
        for (int i = 0; i < headers.size(); i++) {
            int type = headers.get(i)[0];
            byte[] body = bodies.get(i);
            boolean last = (i == headers.size() - 1);
            out.write((last ? 0x80 : 0x00) | (type & 0x7F));
            out.write((body.length >> 16) & 0xFF);
            out.write((body.length >> 8) & 0xFF);
            out.write(body.length & 0xFF);
            out.write(body);
        }

        // 音频帧原样透传
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        out.flush();
    }

    private static byte[] buildVorbisComment(NcmHeader h) throws IOException {
        String vendor = "ncm2audio-android";
        List<String> tags = new ArrayList<String>();
        if (notEmpty(h.title())) tags.add("TITLE=" + h.title());
        if (notEmpty(h.artists())) tags.add("ARTIST=" + h.artists());
        if (notEmpty(h.album())) tags.add("ALBUM=" + h.album());
        if (notEmpty(h.comment())) tags.add("COMMENT=" + h.comment());
        Object id = h.meta.get("musicId");
        if (id instanceof Number) {
            tags.add("NETEASE_TRACK_ID=" + ((Number) id).longValue());
        }
        double g = h.gain();
        if (!Double.isNaN(g)) {
            tags.add("REPLAYGAIN_TRACK_GAIN=" + String.format(java.util.Locale.US, "%.2f dB", g));
        }

        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] v = vendor.getBytes("UTF-8");
        writeIntLE(bo, v.length);
        bo.write(v);
        writeIntLE(bo, tags.size());
        for (String t : tags) {
            byte[] b = t.getBytes("UTF-8");
            writeIntLE(bo, b.length);
            bo.write(b);
        }
        return bo.toByteArray();
    }

    private static byte[] buildPicture(NcmHeader h) throws IOException {
        int[] size = ImageInfo.size(h.cover);
        String mime = "image/jpeg";
        if (h.coverExt.equals("png")) {
            mime = "image/png";
        } else if (h.coverExt.equals("gif")) {
            mime = "image/gif";
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        writeIntBE(bo, 3);                                   // 类型：封面（正面）
        byte[] m = mime.getBytes("ISO-8859-1");
        writeIntBE(bo, m.length);
        bo.write(m);
        writeIntBE(bo, 0);                                   // 描述为空
        writeIntBE(bo, size[0]);                             // 宽
        writeIntBE(bo, size[1]);                             // 高
        writeIntBE(bo, 24);                                  // 色深
        writeIntBE(bo, 0);                                   // 调色板颜色数
        writeIntBE(bo, h.cover.length);
        bo.write(h.cover);
        return bo.toByteArray();
    }

    private static boolean notEmpty(String s) {
        return s != null && s.length() > 0;
    }

    static void writeIntLE(ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF);
        o.write((v >> 8) & 0xFF);
        o.write((v >> 16) & 0xFF);
        o.write((v >> 24) & 0xFF);
    }

    static void writeIntBE(ByteArrayOutputStream o, int v) {
        o.write((v >> 24) & 0xFF);
        o.write((v >> 16) & 0xFF);
        o.write((v >> 8) & 0xFF);
        o.write(v & 0xFF);
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) {
            throw new IOException("文件意外结束");
        }
        return b;
    }

    private static void readFully(InputStream in, byte[] b) throws IOException {
        int done = 0;
        while (done < b.length) {
            int n = in.read(b, done, b.length - done);
            if (n < 0) {
                throw new IOException("文件意外结束");
            }
            done += n;
        }
    }
}
