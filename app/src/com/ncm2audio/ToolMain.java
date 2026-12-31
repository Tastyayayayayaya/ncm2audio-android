package com.ncm2audio;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 桌面端测试入口：在普通 JVM 上跑同一套核心代码，用来验证解密与写标签的正确性。
 * 不参与 APK 打包。
 */
public final class ToolMain {

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("usage: ToolMain <file.ncm|dir> <outDir>");
            return;
        }
        File src = new File(args[0]);
        File outDir = new File(args[1]);
        if (!outDir.exists()) {
            outDir.mkdirs();
        }
        if (src.isDirectory()) {
            File[] fs = src.listFiles();
            if (fs != null) {
                java.util.Arrays.sort(fs);
                for (File f : fs) {
                    if (f.getName().toLowerCase().endsWith(".ncm")) {
                        one(f, outDir);
                    }
                }
            }
        } else {
            one(src, outDir);
        }
    }

    private static void one(File src, File outDir) {
        String stem = src.getName();
        int dot = stem.lastIndexOf('.');
        if (dot > 0) {
            stem = stem.substring(0, dot);
        }
        File tmp = new File(outDir, stem + ".part");
        long t0 = System.currentTimeMillis();
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(tmp)) {
            Converter.Result r = Converter.convert(in, out, true, true, src.length(), null);
            out.close();
            File dst = new File(outDir, stem + "." + r.format);
            if (dst.exists()) {
                dst.delete();
            }
            tmp.renameTo(dst);
            long ms = System.currentTimeMillis() - t0;
            System.out.println(String.format(
                    "OK\t%s\t%s\t%d\t%d ms\tcover=%s\ttags=%s",
                    stem, r.format, dst.length(), ms, r.cover, r.tags));
        } catch (Exception e) {
            if (tmp.exists()) {
                tmp.delete();
            }
            System.out.println("FAIL\t" + stem + "\t" + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
