package com.ncm2audio;

import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 未完成输出的「特殊标签」规则。纯 Java，不依赖 Android，可在 JVM 上单测。
 *
 * <p>转换一个文件前，先在同一输出目录创建伴随标记文件
 * {@code <最终输出名>.ncm2audio-part}（application/octet-stream，零字节）。
 * 数据仍写入以最终名称命名的文件；在数据流正常关闭后，才删除标记文件。
 * 因此：
 * <ul>
 *   <li>只有最终文件、没有标记：上一次已完整转换，可被跳过。</li>
 *   <li>标记存在（即使数据文件尚未创建或只写了一半）：上一次被强杀/断电，
 *       或正常写完但尚未删除标记。统一视为未完成，不当作已转换。</li>
 * </ul>
 *
 * <p>开始转换时 {@link #taggedTargets(Set)} 找出所有带标记的输出名并询问用户：
 * <ul>
 *   <li>「继续并替换」：带标记的名字仍交给 {@link OutputPlan} 占位，但判定为
 *       {@code skip} 后由调用方用 {@link #replaceChosen} 识别为半成品，重新写入并覆盖
 *       同一名字；完成后才删除标记。若只有标记没有数据文件，则用该名字新建。</li>
 *   <li>「跳过半成品」：带标记的名字同样保留在 {@link OutputPlan} 的既有集合中，
 *       从而被当作已存在一样跳过；不创建、不打开写入、不删除标记和半成品。</li>
 * </ul>
 * 没有标记的完整输出在两种方式下都照旧跳过。标记只按文件名识别，不读取或校验数据内容。
 */
final class PartialOutputs {

    /** 标记文件名后缀。不要改动已有版本的存档含义，除非同时迁移旧标记。 */
    static final String TAG_SUFFIX = ".ncm2audio-part";

    private PartialOutputs() {
    }

    /** 某个最终输出名对应的标记文件名。 */
    static String tagName(String finalName) {
        return finalName + TAG_SUFFIX;
    }

    /** 若 name 是未完成标记，返回它标记的最终输出名；普通文件返回 null。 */
    static String targetOfTag(String name) {
        if (name == null || !name.endsWith(TAG_SUFFIX)
                || name.length() <= TAG_SUFFIX.length()) {
            return null;
        }
        return name.substring(0, name.length() - TAG_SUFFIX.length());
    }

    static boolean isTag(String name) {
        return targetOfTag(name) != null;
    }

    /** 目标目录里所有未完成标记所指向的最终输出名（去重；顺序不定）。 */
    static Set<String> taggedTargets(Set<String> directoryNames) {
        Set<String> out = new HashSet<String>();
        if (directoryNames != null) {
            for (String n : directoryNames) {
                String t = targetOfTag(n);
                if (t != null) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    /**
     * 算出交给 {@link OutputPlan} 的「本轮开始前已存在」名字集合。
     *
     * <p>排除标记文件自身，并补上所有被标记的最终名（即使只有标记、还没有数据文件）。
     * 带标记的最终名仍然保留：它原先占的槽位不能被让给新文件。
     * 这样「跳过半成品」时计划直接判 skip，保留原样；「继续并替换」时计划也判 skip，
     * 但调用方通过 {@link #replaceChosen} 知道该名字是半成品，于是重新转换覆盖它。
     * 只有标记、没有数据文件的半成品同样占位，替换时按该名字新建数据文件。
     */
    static Set<String> existingForPlan(Set<String> directoryNames) {
        Set<String> out = new HashSet<String>();
        if (directoryNames == null) {
            return out;
        }
        for (String n : directoryNames) {
            if (n != null && !isTag(n)) {
                out.add(n);
            }
        }
        // 只有标记、数据文件还没创建时，名字本身不在目录里；也必须把它算作已占用槽位。
        out.addAll(taggedTargets(directoryNames));
        return out;
    }

    /**
     * 这个 {@link OutputPlan.Decision} 是否应当无视 skip、执行「重新转换并覆盖」。
     * 仅当用户选择了继续并替换、且该名字确实在开始本轮前已有未完成标记时为 true。
     */
    static boolean replaceChosen(OutputPlan.Decision decision, boolean replacePartials,
                                 Set<String> taggedTargets) {
        return decision != null && decision.skip && replacePartials
                && taggedTargets != null && taggedTargets.contains(decision.name);
    }

    /**
     * 去掉 OutputPlan 为同名文件添加的「 (2)」「 (3)」…重名后缀，得到它所属的源文件名主干。
     * 例：{@code 歌 (2).flac -> 歌}，普通名 {@code 歌.flac -> 歌}。只识别 2..MAX_SLOT 的纯数字后缀，
     * 歌 (Live).flac、歌 (1).flac、歌 (0).flac、歌 (abc).flac 都保持原样。
     */
    static String canonicalStem(String stem) {
        if (stem == null || !stem.endsWith(")")) {
            return stem;
        }
        int open = stem.lastIndexOf(" (");
        if (open < 0) {
            return stem;
        }
        String num = stem.substring(open + 2, stem.length() - 1);
        if (num.isEmpty() || num.length() > 3 || num.charAt(0) == '0') {
            return stem;
        }
        for (int i = 0; i < num.length(); i++) {
            if (num.charAt(i) < '0' || num.charAt(i) > '9') {
                return stem;
            }
        }
        int n;
        try {
            n = Integer.parseInt(num);
        } catch (NumberFormatException e) {
            return stem;
        }
        if (n < 2 || n > OutputPlan.MAX_SLOT) {
            return stem;
        }
        return stem.substring(0, open);
    }

    /**
     * 标记文件名所指向的最终输出属于哪个源主干：先去扩展名，再去重名后缀。
     * 没有扩展名等无法识别的名字返回 null。
     */
    static String stemOfTaggedTarget(String targetName) {
        if (targetName == null) {
            return null;
        }
        int dot = targetName.lastIndexOf('.');
        if (dot <= 0) {
            return null;
        }
        return canonicalStem(targetName.substring(0, dot));
    }

    /** 每个源主干各有多少个已标记的最终输出名（包含有数据、无数据两种情况）。 */
    static Map<String, Integer> taggedCountByStem(Set<String> taggedTargets) {
        Map<String, Integer> out = new HashMap<String, Integer>();
        if (taggedTargets == null) {
            return out;
        }
        for (String t : taggedTargets) {
            String stem = stemOfTaggedTarget(t);
            if (stem == null) {
                continue;
            }
            Integer old = out.get(stem);
            out.put(stem, old == null ? 1 : old.intValue() + 1);
        }
        return out;
    }
}
