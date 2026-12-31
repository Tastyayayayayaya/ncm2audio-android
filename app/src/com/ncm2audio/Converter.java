package com.ncm2audio;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** 把 .ncm 转成不加密的音频，输出流由调用方提供。 */
public final class Converter {

    /** 进度回调。 */
    public interface Progress {
        void onProgress(long read, long total);
    }

    public static final class Result {
        public final String format;
        public final boolean cover;
        public final boolean tags;

        Result(String format, boolean cover, boolean tags) {
            this.format = format;
            this.cover = cover;
            this.tags = tags;
        }
    }

    private Converter() {
    }

    /**
     * @param in         .ncm 输入流（从头开始）
     * @param out        输出流
     * @param wantCover  是否嵌入封面
     * @param wantTags   是否写标签
     * @param totalSize  源文件大小，仅用于进度；未知传 -1
     */
    public static Result convert(InputStream in, OutputStream out,
                                 boolean wantCover, boolean wantTags,
                                 final long totalSize, final Progress progress) throws IOException {

        CountingInputStream cin = new CountingInputStream(in, totalSize, progress);
        NcmHeader h = NcmHeader.read(cin);

        String fmt = h.format;
        if ("flac".equals(fmt)) {
            FlacTagger.write(h.audioStream(), out, h, wantCover, wantTags);
        } else if ("mp3".equals(fmt)) {
            Mp3Tagger.write(h.audioStream(), out, h, wantCover, wantTags);
        } else {
            // 其它格式（ogg/m4a 等）只做解密提取，不做标签处理
            copy(h.audioStream(), out);
        }
        out.flush();
        if (progress != null) {
            progress.onProgress(totalSize > 0 ? totalSize : cin.count, totalSize);
        }
        return new Result(fmt, wantCover && h.cover != null && h.cover.length > 0, wantTags);
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }

    /** 统计已读字节并限频回调。 */
    private static final class CountingInputStream extends FilterInputStream {
        long count;
        private final long total;
        private final Progress progress;
        private int tick;

        CountingInputStream(InputStream in, long total, Progress progress) {
            super(in);
            this.total = total;
            this.progress = progress;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                count++;
                maybe();
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                count += n;
                maybe();
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long s = super.skip(n);
            if (s > 0) {
                count += s;
                maybe();
            }
            return s;
        }

        private void maybe() {
            if (progress == null || total <= 0) {
                return;
            }
            // 每读 512 KB 回调一次，避免刷屏
            if ((count >> 19) != tick) {
                tick = (int) (count >> 19);
                progress.onProgress(count, total);
            }
        }
    }
}
