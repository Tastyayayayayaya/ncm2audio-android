package com.ncm2audio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 通过 su 执行 root 命令：扫描私有目录、读文件大小、像普通流一样读文件。
 * 只依赖 JDK，方便在桌面 JVM 上做单元测试。
 */
public final class RootShell {

    public static final class Result {
        public final int exit;
        public final byte[] out;
        public final String err;

        public Result(int exit, byte[] out, String err) {
            this.exit = exit;
            this.out = out == null ? new byte[0] : out;
            this.err = err == null ? "" : err;
        }

        public String outText() {
            return new String(out, StandardCharsets.UTF_8);
        }
    }

    private RootShell() {
    }

    /** 把任意字符串包成单引号 shell 参数（内部单引号转义成 '\''）。 */
    public static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    public static Result run(String command, long timeoutMs) throws IOException {
        return exec(new String[]{"su", "-c", command}, timeoutMs);
    }

    public static Result exec(String[] argv, long timeoutMs) throws IOException {
        Process p = new ProcessBuilder(argv).start();
        try {
            p.getOutputStream().close();
        } catch (IOException ignored) {
        }
        Drain out = new Drain(p.getInputStream());
        Drain err = new Drain(p.getErrorStream());
        out.start();
        err.start();
        try {
            boolean finished = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                p.destroy();
                throw new IOException("Root 命令超时（" + timeoutMs + "ms）");
            }
            out.join(2000);
            err.join(2000);
            return new Result(p.exitValue(), out.bytes(), err.text());
        } catch (InterruptedException e) {
            p.destroy();
            Thread.currentThread().interrupt();
            throw new IOException("Root 命令被中断");
        }
    }

    /** 执行 id 确认已拿到 uid=0，返回 id 的输出。 */
    public static String verify() throws IOException {
        Result r = run("id", 60000);
        String o = r.outText().trim();
        if (r.exit != 0 || o.indexOf("uid=0") < 0) {
            String e = r.err.trim();
            throw new IOException("没有拿到 Root 权限" + (e.isEmpty() ? "" : "：" + e));
        }
        return o;
    }

    /**
     * 应用运行在 Android 的私有挂载命名空间里：/data/data 和 /data/user/0 下只暴露自己的目录。
     * 其他应用的私有数据在 root 下可以通过 /data_mirror/data_ce/null/0/<包名> 访问。
     * 所以用户填 /data/data/... 或 /data/user/0/... 时，如果镜像路径存在，自动换用镜像路径。
     */
    public static String resolveDir(String dir) {
        String rest = null;
        if (dir.equals("/data/data")) {
            rest = "";
        } else if (dir.startsWith("/data/data/")) {
            rest = dir.substring("/data/data".length());
        } else if (dir.equals("/data/user/0")) {
            rest = "";
        } else if (dir.startsWith("/data/user/0/")) {
            rest = dir.substring("/data/user/0".length());
        }
        if (rest == null) {
            return dir;
        }
        String mirror = "/data_mirror/data_ce/null/0" + rest;
        try {
            Result r = run("test -e " + quote(mirror), 15000);
            if (r.exit == 0) {
                return mirror;
            }
        } catch (IOException ignored) {
            // 镜像路径不可用时继续用原路径
        }
        return dir;
    }

    /** 列出 dir 下所有普通文件的绝对路径（可选递归子目录）。 */
    public static List<String> findFiles(String dir, boolean recursive) throws IOException {
        dir = resolveDir(dir);
        String d = quote(dir);
        String depth = recursive ? "" : " -maxdepth 1";
        Result r = run("find " + d + depth + " -type f -print 2>/dev/null", 120000);
        if (r.exit != 0 && r.out.length == 0) {
            Result r2 = run("find " + d + depth + " -type f -print", 120000);
            if (r2.exit != 0) {
                String e = r2.err.trim();
                if (e.isEmpty()) {
                    e = "退出码 " + r2.exit;
                }
                throw new IOException("扫描失败：" + e);
            }
            r = r2;
        }
        List<String> out = new ArrayList<String>();
        String text = r.outText();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == '\n') {
                if (i > start) {
                    String line = text.substring(start, i);
                    if (line.endsWith("\r")) {
                        line = line.substring(0, line.length() - 1);
                    }
                    if (!line.isEmpty()) {
                        out.add(line);
                    }
                }
                start = i + 1;
            }
        }
        return out;
    }

    /** 批量取文件大小；结果与 paths 一一对应，失败的位置为 0。 */
    public static long[] sizes(List<String> paths) {
        long[] out = new long[paths.size()];
        int i = 0;
        while (i < paths.size()) {
            int j = i;
            StringBuilder sb = new StringBuilder("stat -c %s");
            while (j < paths.size()) {
                String q = quote(paths.get(j));
                if (j > i && sb.length() + q.length() + 1 > 48000) {
                    break;
                }
                sb.append(' ').append(q);
                j++;
            }
            boolean ok = false;
            try {
                Result r = run(sb.toString(), 60000);
                if (r.exit == 0) {
                    String[] lines = r.outText().trim().split("\\r?\\n");
                    if (lines.length == j - i) {
                        for (int k = i; k < j; k++) {
                            try {
                                out[k] = Long.parseLong(lines[k - i].trim());
                            } catch (NumberFormatException ignored) {
                                out[k] = 0;
                            }
                        }
                        ok = true;
                    }
                }
            } catch (IOException ignored) {
            }
            if (!ok) {
                for (int k = i; k < j; k++) {
                    out[k] = sizeOf(paths.get(k));
                }
            }
            i = j;
        }
        return out;
    }

    static long sizeOf(String path) {
        try {
            Result r = run("stat -c %s " + quote(path), 30000);
            if (r.exit == 0) {
                return Long.parseLong(r.outText().trim());
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    /** 以 root 权限读文件：su -c cat 的子进程 stdout。 */
    public static InputStream open(String path) throws IOException {
        Process p;
        try {
            p = new ProcessBuilder(new String[]{"su", "-c", "cat " + quote(path) + " 2>/dev/null"}).start();
        } catch (IOException e) {
            throw new IOException("无法启动 su：" + e.getMessage());
        }
        try {
            p.getOutputStream().close();
        } catch (IOException ignored) {
        }
        return new RootStream(p);
    }

    public static final class RootStream extends InputStream {
        private final Process proc;
        private final InputStream in;

        RootStream(Process proc) {
            this.proc = proc;
            this.in = proc.getInputStream();
        }

        @Override
        public int read() throws IOException {
            return in.read();
        }

        @Override
        public int read(byte[] b) throws IOException {
            return in.read(b);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            return in.read(b, off, len);
        }

        @Override
        public void close() throws IOException {
            try {
                in.close();
            } catch (IOException ignored) {
            }
            proc.destroy();
        }
    }

    static final class Drain extends Thread {
        private final InputStream in;
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        Drain(InputStream in) {
            this.in = in;
            setDaemon(true);
        }

        @Override
        public void run() {
            byte[] b = new byte[8192];
            try {
                int n;
                while ((n = in.read(b)) > 0) {
                    buf.write(b, 0, n);
                }
            } catch (IOException ignored) {
            } finally {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }

        byte[] bytes() {
            return buf.toByteArray();
        }

        String text() {
            return new String(bytes(), StandardCharsets.UTF_8).trim();
        }
    }
}
