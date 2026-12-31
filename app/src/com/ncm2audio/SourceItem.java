package com.ncm2audio;

import android.net.Uri;

/**
 * 一个待转换的源文件。两种来源：
 *   - SAF（系统文件选择器）给的内容 Uri；
 *   - root 下的绝对路径（读私有目录用）。
 */
public final class SourceItem {
    public final Uri uri;          // SAF 来源（root 来源为 null）
    public final String rootPath;  // root 来源的绝对路径（SAF 来源为 null）
    public final String name;      // 文件名（不含路径），用来生成输出文件名
    public final String display;   // 日志/状态里显示的名字（子目录里的是相对路径）
    public final long size;        // 源文件字节数，未知为 0

    private SourceItem(Uri uri, String rootPath, String name, String display, long size) {
        this.uri = uri;
        this.rootPath = rootPath;
        this.name = name;
        this.display = display;
        this.size = size > 0 ? size : 0;
    }

    public static SourceItem fromSaf(Uri uri, String name, String display, long size) {
        return new SourceItem(uri, null, name, display, size);
    }

    public static SourceItem fromRoot(String path, String name, String display, long size) {
        return new SourceItem(null, path, name, display, size);
    }

    public boolean isRoot() {
        return rootPath != null;
    }
}
