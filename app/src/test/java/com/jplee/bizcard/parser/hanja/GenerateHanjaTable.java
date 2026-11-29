package com.jplee.bizcard.parser.hanja;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 파서의 한자 → 한글 독음표(app/src/main/resources/com/jplee/bizcard/parser/hanja_hangul.tsv)를 만드는 생성기.
 *
 * <p>원본: Unicode Unihan 데이터베이스(https://www.unicode.org/Public/UCD/latest/ucd/Unihan.zip,
 * Unicode License V3). Unihan 원본 파일은 저장소에 넣지 않아요. 내려받아 압축을 푼 폴더를 넘겨 실행해요.
 *
 * <pre>
 * java app/src/test/java/com/jplee/bizcard/parser/hanja/GenerateHanjaTable.java \
 *     &lt;Unihan 압축 푼 폴더&gt; app/src/main/resources/com/jplee/bizcard/parser/hanja_hangul.tsv [Unihan.zip 경로]
 * </pre>
 *
 * <p>범위: CJK 통합 한자 기본 영역(U+4E00–U+9FFF)과 CJK 호환 한자(U+F900–U+FAFF).
 *
 * <p>대표 독음 고르기:
 * <ol>
 *   <li>kHangul(예: "금:0E 김:0N")이 있으면, 교육용(E) 독음 → 인명용(N) 독음 → 나머지 순으로 앞선 것을 대표로 써요.
 *       kHangul은 독음을 가나다순으로 늘어놓아서 첫 독음이 대표가 아니에요(예: 北 "배:0N 북:0E" → 북).</li>
 *   <li>kHangul이 없으면 같은 글자의 다른 꼴에서 빌려요: 호환 한자는 kCompatibilityVariant(통합 한자),
 *       간체자는 kTraditionalVariant(번체자), 그다음 kZVariant(모양만 다른 같은 글자).</li>
 *   <li>그래도 없으면 kKorean(예일 로마자, 예: "KWAN")을 한글로 바꿔 써요.</li>
 * </ol>
 * 두음법칙은 표에 넣지 않아요(본음 그대로). 파서가 낱말 첫머리에서 적용해요.
 *
 * <p>JUnit 테스트가 아니에요. 단위 테스트 소스에 두는 이유는 앱(APK)에 들어가지 않게 하기 위해서예요.
 * Java 17로도 컴파일돼야 해요(단위 테스트 컴파일에 함께 포함돼요).
 */
public final class GenerateHanjaTable {

    private static final String[] VARIANT_FIELDS = {"kCompatibilityVariant", "kTraditionalVariant", "kZVariant"};

    private GenerateHanjaTable() {}

    static boolean inRange(int cp) {
        return (cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0xF900 && cp <= 0xFAFF);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("사용법: java GenerateHanjaTable.java <Unihan 폴더> <출력 tsv> [Unihan.zip]");
            System.exit(2);
        }
        Path dir = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        String zipHash = args.length >= 3 ? sha256(Paths.get(args[2])) : "";

        Map<Integer, Map<String, String>> fields = new HashMap<>();
        String version = readFields(dir.resolve("Unihan_Readings.txt"), fields, "kHangul", "kKorean");
        readFields(dir.resolve("Unihan_Variants.txt"), fields, "kTraditionalVariant", "kZVariant");
        readFields(dir.resolve("Unihan_IRGSources.txt"), fields, "kCompatibilityVariant");
        String date = headerValue(dir.resolve("Unihan_Readings.txt"), "# Date: ");

        TreeMap<Integer, List<String>> table = new TreeMap<>();
        Map<String, Integer> stats = new LinkedHashMap<>();
        for (Map.Entry<Integer, Map<String, String>> e : fields.entrySet()) {
            int cp = e.getKey();
            if (!inRange(cp)) continue;
            List<String> readings = fromHangul(e.getValue().get("kHangul"));
            String source = "kHangul";
            if (readings.isEmpty()) {
                for (String field : VARIANT_FIELDS) {
                    readings = fromVariants(cp, e.getValue().get(field), fields);
                    if (!readings.isEmpty()) {
                        source = field;
                        break;
                    }
                }
            }
            if (readings.isEmpty()) {
                readings = fromYale(e.getValue().get("kKorean"));
                source = "kKorean";
            }
            if (readings.isEmpty()) continue;
            table.put(cp, readings);
            stats.merge(source, 1, Integer::sum);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("# 한자 → 한글 독음표 (명함첩 파서용, 자동 생성 파일이에요. 직접 고치지 말고 생성기를 다시 돌려요.)\n");
        sb.append("# 원본: Unicode Unihan ").append(version).append(" (").append(date).append(")")
            .append(", https://www.unicode.org/Public/").append(version).append("/ucd/Unihan.zip\n");
        if (!zipHash.isEmpty()) sb.append("# 원본 SHA-256: ").append(zipHash).append('\n');
        sb.append("# 라이선스: Unicode License V3 (같은 폴더의 hanja_hangul_LICENSE.txt)\n");
        sb.append("# 생성기: app/src/test/java/com/jplee/bizcard/parser/hanja/GenerateHanjaTable.java\n");
        sb.append("# 범위: U+4E00-U+9FFF, U+F900-U+FAFF. 글자 ").append(table.size()).append("자 (출처별 ")
            .append(stats).append(")\n");
        sb.append("# 형식: 코드포인트(16진수)<TAB>대표 독음[ 다른 독음 ...]. 두음법칙을 적용하지 않은 본음이에요.\n");
        for (Map.Entry<Integer, List<String>> e : table.entrySet()) {
            sb.append(String.format("%04X", e.getKey())).append('\t').append(String.join(" ", e.getValue())).append('\n');
        }
        Files.write(out, sb.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("Unihan " + version + " → " + out + ": " + table.size() + "자 " + stats);
    }

    /** kHangul 값("금:0E 김:0N")을 대표 독음이 앞에 오게 정렬해요: E(교육용) → N(인명용) → 나머지, 같으면 원래 순서. */
    static List<String> fromHangul(String value) {
        List<String> result = new ArrayList<>();
        if (value == null || value.isEmpty()) return result;
        String best = null;
        int bestScore = -1;
        for (String item : value.trim().split(" +")) {
            String syllable = item.contains(":") ? item.substring(0, item.indexOf(':')) : item;
            String tags = item.contains(":") ? item.substring(item.indexOf(':') + 1) : "";
            if (syllable.length() != 1 || !isHangulSyllable(syllable.charAt(0))) continue;
            if (!result.contains(syllable)) result.add(syllable);
            int score = (tags.indexOf('E') >= 0 ? 2 : 0) + (tags.indexOf('N') >= 0 ? 1 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = syllable;
            }
        }
        if (best != null) {
            result.remove(best);
            result.add(0, best);
        }
        return result;
    }

    /** "U+5340 U+533A<kSource" 꼴의 이체자 목록에서 자기 자신이 아닌 첫 글자의 kHangul을 빌려요. */
    static List<String> fromVariants(int self, String value, Map<Integer, Map<String, String>> fields) {
        List<String> none = new ArrayList<>();
        if (value == null || value.isEmpty()) return none;
        for (String item : value.trim().split(" +")) {
            String code = item.contains("<") ? item.substring(0, item.indexOf('<')) : item;
            if (!code.startsWith("U+")) continue;
            int target = Integer.parseInt(code.substring(2), 16);
            if (target == self) continue;
            Map<String, String> f = fields.get(target);
            List<String> readings = fromHangul(f == null ? null : f.get("kHangul"));
            if (!readings.isEmpty()) return readings;
        }
        return none;
    }

    private static final String[][] YALE_INITIALS = {
        {"KK", "1"}, {"TT", "4"}, {"PP", "8"}, {"SS", "10"}, {"CC", "13"},
        {"KH", "15"}, {"TH", "16"}, {"PH", "17"}, {"CH", "14"},
        {"K", "0"}, {"N", "2"}, {"T", "3"}, {"L", "5"}, {"M", "6"}, {"P", "7"}, {"S", "9"}, {"C", "12"}, {"H", "18"},
    };
    private static final String[][] YALE_VOWELS = {
        {"YAY", "3"}, {"YEY", "7"}, {"WAY", "10"}, {"WEY", "15"},
        {"AY", "1"}, {"EY", "5"}, {"YA", "2"}, {"YE", "6"}, {"YO", "12"}, {"YU", "17"},
        {"WA", "9"}, {"WE", "14"}, {"WI", "16"}, {"WU", "13"}, {"OY", "11"}, {"UY", "19"},
        {"A", "0"}, {"E", "4"}, {"O", "8"}, {"U", "18"}, {"I", "20"},
    };
    private static final String[][] YALE_FINALS = {
        {"NG", "21"}, {"K", "1"}, {"N", "4"}, {"T", "7"}, {"L", "8"}, {"M", "16"}, {"P", "17"}, {"S", "19"},
    };

    /** kKorean(예일 로마자, 예: "KWAN WAN")을 한글 음절로 바꿔요. 해석하지 못한 독음은 건너뛰어요. */
    static List<String> fromYale(String value) {
        List<String> result = new ArrayList<>();
        if (value == null || value.isEmpty()) return result;
        for (String item : value.trim().split(" +")) {
            String syllable = yaleToHangul(item);
            if (syllable != null && !result.contains(syllable)) result.add(syllable);
        }
        return result;
    }

    static String yaleToHangul(String yale) {
        String s = yale.toUpperCase();
        int initial = 11; // ㅇ
        for (String[] i : YALE_INITIALS) {
            if (s.startsWith(i[0])) {
                initial = Integer.parseInt(i[1]);
                s = s.substring(i[0].length());
                break;
            }
        }
        Integer vowel = null;
        for (String[] v : YALE_VOWELS) {
            if (s.startsWith(v[0])) {
                vowel = Integer.parseInt(v[1]);
                s = s.substring(v[0].length());
                break;
            }
        }
        if (vowel == null) return null;
        int fin = 0;
        if (!s.isEmpty()) {
            for (String[] f : YALE_FINALS) {
                if (s.equals(f[0])) {
                    fin = Integer.parseInt(f[1]);
                    s = "";
                    break;
                }
            }
            if (!s.isEmpty()) return null;
        }
        return String.valueOf((char) (0xAC00 + (initial * 21 + vowel) * 28 + fin));
    }

    static boolean isHangulSyllable(char c) {
        return c >= 0xAC00 && c <= 0xD7A3;
    }

    /** Unihan 파일에서 원하는 필드만 읽어요. 돌려주는 값은 헤더의 유니코드 버전이에요. */
    private static String readFields(Path file, Map<Integer, Map<String, String>> fields, String... wanted) throws IOException {
        String version = "";
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.startsWith("# Unicode Version ")) version = line.substring("# Unicode Version ".length()).trim();
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            String[] parts = line.split("\t", 3);
            if (parts.length < 3 || !parts[0].startsWith("U+")) continue;
            for (String w : wanted) {
                if (w.equals(parts[1])) {
                    int cp = Integer.parseInt(parts[0].substring(2), 16);
                    fields.computeIfAbsent(cp, k -> new HashMap<>()).put(w, parts[2].trim());
                }
            }
        }
        return version;
    }

    private static String headerValue(Path file, String prefix) throws IOException {
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.startsWith(prefix)) return line.substring(prefix.length()).trim();
            if (!line.startsWith("#")) break;
        }
        return "";
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(Files.readAllBytes(file));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02X", b));
        return sb.toString();
    }
}
