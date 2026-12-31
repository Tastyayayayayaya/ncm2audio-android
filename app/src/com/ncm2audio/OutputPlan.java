package com.ncm2audio;

import java.util.HashSet;
import java.util.Set;

/**
 * 决定批量转换时每个源文件的输出名，以及是否应跳过。纯 Java，不依赖 Android，可在 JVM 上单测。
 *
 * <p>输出目录是平铺的：同名源会用 {@code name (2).ext}、{@code name (3).ext} … 区分。为了在重复运行时
 * 跳过已经转换过的文件，同时又不把「同一批里另一个同名源刚写出的文件」误判为已有结果，规则是：
 * <ul>
 *   <li>本轮开始前就存在的名字按顺序（base、(2)、(3)…）匹配本批同基名的源；每匹配到一个可用的旧文件，
 *       就返回 skip，并把它标记为已被本批前一个源占用，后面的同名源不会再次认领它。</li>
 *   <li>本轮新写出的名字也占用名字；后一个同名源会继续找下一个尚未占用的后缀并正常转换。</li>
 *   <li>旧目录里只有 {@code name (2).ext} 而没有 base 时，优先补写 base；已有 (2) 可作为后一个同名源的
 *       跳过结果。没有任何占用时直接用 base。</li>
 * </ul>
 *
 * <p>判定依据是文件名，不读取旧输出内容；目录里若有人工放入的同名文件，也可能按「已转换」跳过。
 * 平铺重名且源集合/顺序变化时（例如上一轮同时转换了两个同名源、这一轮只选其中第二个），无法从文件名
 * 判断旧文件属于哪个源，可能重新转换或误跳过，这属于仅按文件名判断的固有限制。
 */
final class OutputPlan {

    static final int MAX_SLOT = 999;

    static final class Decision {
        final String name;
        final boolean skip;

        Decision(String name, boolean skip) {
            this.name = name;
            this.skip = skip;
        }
    }

    private final Set<String> existingAtStart;
    private final Set<String> claimedExisting = new HashSet<String>();
    private final Set<String> producedThisRun = new HashSet<String>();

    OutputPlan(Set<String> existingAtStart) {
        this.existingAtStart = existingAtStart == null
                ? new HashSet<String>() : new HashSet<String>(existingAtStart);
    }

    /**
     * @param baseName 优先输出名，例如 {@code 标题.flac}
     * @return skip=true 表示该名字是本轮开始前已有的输出，应跳过；否则 name 是本次应创建的文件名
     */
    Decision decide(String baseName) {
        if (baseName == null || baseName.isEmpty()) {
            throw new IllegalArgumentException("输出文件名为空");
        }
        int dot = baseName.lastIndexOf('.');
        String stem = dot > 0 ? baseName.substring(0, dot) : baseName;
        String ext = dot > 0 ? baseName.substring(dot) : "";
        for (int i = 1; i <= MAX_SLOT; i++) {
            String cand = i == 1 ? baseName : (stem + " (" + i + ")" + ext);
            if (existingAtStart.contains(cand)) {
                if (!claimedExisting.contains(cand)) {
                    claimedExisting.add(cand);
                    return new Decision(cand, true);
                }
                continue;   // 已作为本批更早的同名源的「已转换」结果被占用
            }
            if (!producedThisRun.contains(cand)) {
                producedThisRun.add(cand);
                return new Decision(cand, false);
            }
        }
        throw new IllegalStateException("同名输出文件太多：" + baseName);
    }
}
