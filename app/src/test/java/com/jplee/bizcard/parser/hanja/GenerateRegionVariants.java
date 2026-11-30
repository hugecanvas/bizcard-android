package com.jplee.bizcard.parser.hanja;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 행정구역 한자 표기(admin_regions_hanja.tsv)에 쓴 글자마다 같은 글자의 다른 꼴을 Unihan에서 찾아 V 줄을 다시 만드는 생성기.
 * 인식기가 간체자·중국 번체·일본 신자체로 내놓아도 같은 글자로 비교하려고 써요(區·区, 鎭·鎮·镇, 龍·龙·竜).
 *
 * <pre>
 * java app/src/test/java/com/jplee/bizcard/parser/hanja/GenerateRegionVariants.java \
 *     &lt;Unihan 압축 푼 폴더&gt; app/src/main/resources/com/jplee/bizcard/parser/admin_regions_hanja.tsv
 * </pre>
 *
 * <p>관계
 * <ul>
 *   <li>모양만 다른 같은 글자(kZVariant·kCompatibilityVariant)는 양쪽으로 따라가요(鎭 = 鎮).</li>
 *   <li>간체자·신자체는 번체자에서 내려가는 쪽만 봐요(鎭 → 镇). 거슬러 올라가면 간체자 하나로 합쳐진 다른 글자가
 *       섞여요(臺 → 台 → 颱, 谷 → 穀).</li>
 *   <li>뜻만 같은 글자(kSemanticVariant)는 다른 지명이 섞일 수 있어 쓰지 않고, 국내 지명에서 같이 쓰는 글자만
 *       {@link #KOREAN_PAIRS}에 적어요.</li>
 * </ul>
 *
 * <p>글자 하나가 표기에 쓴 글자 두 개에 모두 이어지면(예: 钟 → 鍾·鐘) 서로 다른 지명이 같은 것으로 비교될 수 있어서 실패해요.
 *
 * <p>JUnit 테스트가 아니에요. Java 17로도 컴파일돼야 해요(단위 테스트 컴파일에 함께 포함돼요).
 */
public final class GenerateRegionVariants {

    /** 모양만 다른 글자를 이어서 따라가는 횟수(鄕 = 鄉 = 郷) */
    private static final int MAX_SAME_STEPS = 2;

    /** 국내 지명에서 같은 글자로 쓰는 꼴(표기에 쓴 글자 → 다른 꼴). Unihan의 위 관계로는 이어지지 않는 것만 적어요. */
    private static final Map<String, String> KOREAN_PAIRS = koreanPairs();

    private GenerateRegionVariants() {}

    private static Map<String, String> koreanPairs() {
        Map<String, String> pairs = new LinkedHashMap<>();
        // 한국 글꼴과 중국 글꼴에서 코드가 다른 같은 글자
        pairs.put("淸", "清");   // 충청도, 청주시, 산청군
        pairs.put("靑", "青");   // 청양군, 청송군
        pairs.put("尙", "尚");   // 경상도, 상주시
        pairs.put("甕", "瓮");   // 옹진군
        pairs.put("島", "嶋");   // 영도구, 완도군
        pairs.put("群", "羣");   // 군산시
        pairs.put("鍾", "鐘");   // 종로구: 鐘路區로도 흔히 써요
        pairs.put("巖", "岩");   // 영암군: 靈岩郡
        pairs.put("峰", "峯");   // 도봉구: 道峯區
        pairs.put("岳", "嶽");   // 관악구: 冠嶽區
        pairs.put("鷄", "雞鸡鶏"); // 계룡시
        pairs.put("臺", "台坮"); // 해운대구: 海雲台區
        pairs.put("鬱", "郁欝"); // 울릉군의 간체는 郁陵
        pairs.put("陜", "陝陕"); // 합천군: 陝川으로도 써요
        return pairs;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("사용법: java GenerateRegionVariants.java <Unihan 폴더> <admin_regions_hanja.tsv>");
            System.exit(2);
        }
        Path dir = Paths.get(args[0]);
        Path file = Paths.get(args[1]);
        Path variantsFile = dir.resolve("Unihan_Variants.txt");
        Map<Integer, Set<Integer>> same = new HashMap<>();
        readRelations(variantsFile, "kZVariant", same, true, true);
        readRelations(dir.resolve("Unihan_IRGSources.txt"), "kCompatibilityVariant", same, true, true);
        // 번체자 → 간체자·신자체
        Map<Integer, Set<Integer>> simpler = new HashMap<>();
        readRelations(variantsFile, "kSimplifiedVariant", simpler, true, false);
        readRelations(variantsFile, "kTraditionalVariant", simpler, false, true);
        readRelations(variantsFile, "kJapaneseNewVariant", simpler, true, false);
        readRelations(variantsFile, "kJapaneseOldVariant", simpler, false, true);

        List<String> kept = new ArrayList<>();
        Set<Integer> used = new TreeSet<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.startsWith("V\t")) continue;
            kept.add(line);
            if (line.startsWith("S\t") || line.startsWith("G\t")) {
                line.codePoints().filter(GenerateHanjaTable::inRange).forEach(used::add);
            }
        }
        while (!kept.isEmpty() && kept.get(kept.size() - 1).isEmpty()) kept.remove(kept.size() - 1);

        Map<Integer, Integer> owner = new HashMap<>();
        TreeMap<Integer, Set<Integer>> classes = new TreeMap<>();
        List<String> conflicts = new ArrayList<>();
        for (int cp : used) {
            Set<Integer> variants = withSame(Set.of(cp), same, used);
            Set<Integer> lower = new TreeSet<>();
            for (int v : variants) lower.addAll(simpler.getOrDefault(v, Set.of()));
            lower.removeIf(v -> v != cp && used.contains(v));
            variants.addAll(withSame(lower, same, used));
            String extra = KOREAN_PAIRS.get(new String(Character.toChars(cp)));
            if (extra != null) extra.codePoints().forEach(variants::add);
            variants.remove(cp);
            variants.removeIf(v -> !GenerateHanjaTable.inRange(v));
            for (int v : variants) {
                Integer before = owner.putIfAbsent(v, cp);
                if (used.contains(v)) conflicts.add(text(cp) + "의 다른 꼴 " + text(v) + "도 표기에 쓴 글자예요");
                if (before != null) conflicts.add(text(v) + " → " + text(before) + "·" + text(cp));
            }
            if (!variants.isEmpty()) classes.put(cp, variants);
        }
        if (!conflicts.isEmpty()) {
            System.err.println("한 글자가 지명 글자 여러 개에 이어져요: " + String.join(", ", conflicts));
            System.exit(1);
        }
        StringBuilder sb = new StringBuilder();
        for (String line : kept) sb.append(line).append('\n');
        sb.append("\n# 같은 글자의 다른 꼴 (GenerateRegionVariants.java가 만든 부분)\n");
        for (Map.Entry<Integer, Set<Integer>> e : classes.entrySet()) {
            sb.append("V\t").append(text(e.getKey()));
            for (int v : e.getValue()) sb.append(text(v));
            sb.append('\n');
        }
        Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("지명 글자 " + used.size() + "자 중 " + classes.size() + "자에 다른 꼴 " + owner.size() + "자");
    }

    /** [starts]와, 거기서 모양만 다른 관계를 따라가 닿는 글자들. 지명 표기에 쓴 다른 글자는 그 글자의 것이라 넣지 않아요. */
    private static Set<Integer> withSame(Set<Integer> starts, Map<Integer, Set<Integer>> same, Set<Integer> used) {
        Set<Integer> found = new TreeSet<>(starts);
        Set<Integer> current = new TreeSet<>(starts);
        for (int step = 0; step < MAX_SAME_STEPS; step++) {
            Set<Integer> next = new TreeSet<>();
            for (int cp : current) {
                for (int target : same.getOrDefault(cp, Set.of())) {
                    if (!used.contains(target) && found.add(target)) next.add(target);
                }
            }
            current = next;
        }
        return found;
    }

    /** [forward]면 글자 → 값, [backward]면 값 → 글자 방향을 넣어요. */
    private static void readRelations(
        Path file, String field, Map<Integer, Set<Integer>> into, boolean forward, boolean backward
    ) throws IOException {
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (!line.startsWith("U+")) continue;
            String[] parts = line.split("\t", 3);
            if (parts.length < 3 || !parts[1].equals(field)) continue;
            int self = Integer.parseInt(parts[0].substring(2), 16);
            for (String item : parts[2].trim().split(" +")) {
                String code = item.contains("<") ? item.substring(0, item.indexOf('<')) : item;
                if (!code.startsWith("U+")) continue;
                int target = Integer.parseInt(code.substring(2), 16);
                if (target == self) continue;
                if (forward) into.computeIfAbsent(self, k -> new TreeSet<>()).add(target);
                if (backward) into.computeIfAbsent(target, k -> new TreeSet<>()).add(self);
            }
        }
    }

    private static String text(int cp) {
        return new String(Character.toChars(cp));
    }
}
