package com.jplee.bizcard.parser.hanja;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 전국 법정동(읍·면·동·가·리) 목록(app/src/main/resources/com/jplee/bizcard/parser/legal_dongs.tsv)을 만드는 생성기.
 *
 * <p>원본: 행정표준코드관리시스템(행정안전부, https://www.code.go.kr)의 "법정동코드 전체자료" zip. 저장소에는 넣지 않아요.
 *
 * <pre>
 * java app/src/test/java/com/jplee/bizcard/parser/hanja/GenerateLegalDongs.java \
 *     &lt;법정동코드 전체자료.zip&gt; app/src/main/resources/com/jplee/bizcard/parser/legal_dongs.tsv
 * </pre>
 *
 * <p>만드는 방법
 * <ul>
 *   <li>없어진(폐지) 이름도 따로 넣어요. 명함에는 바뀌기 전 주소가 오래 남기 때문이에요. 꼭 같을 때만 받고, 오인식을
 *       바로잡을 때는 지금 이름만 써요(강남구의 옛 이름 가락동으로 고치면 다른 구의 동이 돼요).</li>
 *   <li>옛 시도 이름(직할시·강원도·전라남도 …)은 지금 시도로 모아요({@link #CURRENT_SIDO}). 전남과 광주는 2026-07-01부터
 *       전남광주통합특별시예요.</li>
 *   <li>같은 시군구 안에서 이름이 같은 리를 구별하려고 붙인 한자(기암리(岐岩))는 빼요.</li>
 * </ul>
 *
 * <p>JUnit 테스트가 아니에요. Java 17로도 컴파일돼야 해요(단위 테스트 컴파일에 함께 포함돼요).
 */
public final class GenerateLegalDongs {

    /** 옛 시도 이름 → 지금 시도 이름 */
    private static final Map<String, String> CURRENT_SIDO = currentSido();

    /** 직할시가 되기 전의 도 소속 시(1980년대 이전). 지금의 광역시 이름과 헷갈려서 넣지 않아요. */
    private static final List<String> BEFORE_METROPOLITAN = List.of("부산시", "대구시", "인천시", "대전시");

    private GenerateLegalDongs() {}

    private static Map<String, String> currentSido() {
        Map<String, String> m = new HashMap<>();
        m.put("강원도", "강원특별자치도");
        m.put("전라북도", "전북특별자치도");
        m.put("제주도", "제주특별자치도");
        m.put("전라남도", "전남광주통합특별시");
        m.put("광주광역시", "전남광주통합특별시");
        m.put("광주직할시", "전남광주통합특별시");
        m.put("부산직할시", "부산광역시");
        m.put("대구직할시", "대구광역시");
        m.put("인천직할시", "인천광역시");
        m.put("대전직할시", "대전광역시");
        return m;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("사용법: java GenerateLegalDongs.java <법정동코드 전체자료.zip> <출력 tsv>");
            System.exit(2);
        }
        byte[] zip = Files.readAllBytes(Paths.get(args[0]));
        Path out = Paths.get(args[1]);
        LocalDate[] date = new LocalDate[1];
        String text = new String(firstEntry(zip, date), Charset.forName("MS949"));

        // "시도\t시군구[ 일반구]" → 읍면동 → 리. 지금 이름과 없어진 이름을 따로 모아요.
        TreeMap<String, TreeMap<String, TreeSet<String>>> current = new TreeMap<>();
        TreeMap<String, TreeMap<String, TreeSet<String>>> old = new TreeMap<>();
        int live = 0;
        int abolished = 0;
        for (String line : text.split("\r?\n")) {
            String[] cols = line.split("\t");
            if (cols.length < 3 || !cols[0].matches("[0-9]{10}")) continue;
            List<String> path = path(cols[1]);
            if (path == null) continue;
            boolean exists = cols[2].trim().equals("존재");
            if (exists) live++; else abolished++;
            TreeSet<String> villages = (exists ? current : old).computeIfAbsent(path.get(0), k -> new TreeMap<>())
                .computeIfAbsent(path.get(1), k -> new TreeSet<>());
            if (path.size() > 2) villages.add(path.get(2));
        }

        int[] counts = new int[2];
        StringBuilder body = new StringBuilder();
        TreeSet<String> regions = new TreeSet<>(current.keySet());
        regions.addAll(old.keySet());
        for (String region : regions) {
            TreeMap<String, TreeSet<String>> now = current.getOrDefault(region, new TreeMap<>());
            // 없어진 이름은 지금 이름에 없는 것만 남겨요.
            TreeMap<String, TreeSet<String>> gone = new TreeMap<>();
            for (Map.Entry<String, TreeSet<String>> area : old.getOrDefault(region, new TreeMap<>()).entrySet()) {
                TreeSet<String> villages = new TreeSet<>(area.getValue());
                if (now.containsKey(area.getKey())) {
                    villages.removeAll(now.get(area.getKey()));
                    if (villages.isEmpty()) continue;
                }
                gone.put(area.getKey(), villages);
            }
            body.append(region).append('\t').append(join(now, counts)).append('\t').append(join(gone, counts)).append('\n');
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# 전국 법정동(읍·면·동·가·리) 목록 — 한자 주소의 동 이름 검증용 (자동 생성 파일이에요. 직접 고치지 말고 생성기를 다시 돌려요.)\n");
        sb.append("# 원본: 행정표준코드관리시스템(행정안전부) 법정동코드 전체자료, https://www.code.go.kr\n");
        sb.append("# 기준일: ").append(date[0]).append('\n');
        sb.append("# 원본 zip SHA-256: ").append(sha256(zip)).append('\n');
        sb.append("# 생성기: app/src/test/java/com/jplee/bizcard/parser/hanja/GenerateLegalDongs.java\n");
        sb.append("# 원본에서 지금 쓰는 이름 ").append(live).append("개, 없어진 이름 ").append(abolished)
            .append("개를 시도·시군구별로 모아 시군구 ").append(regions.size()).append("곳, 읍면동 ").append(counts[0])
            .append("개, 리 ").append(counts[1]).append("개예요.\n");
        sb.append("# 형식(탭 구분): <지금 시도> <시군구[ 일반구]>(세종은 빈칸) <지금 읍면동 …> <없어진 읍면동 …>\n");
        sb.append("#   리가 있으면 읍면동 뒤에 :리,리,… 없어진 쪽의 리는 그 읍면동에서 없어진 리만이에요.\n");
        sb.append(body);
        Files.write(out, sb.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("기준일 " + date[0] + " → " + out + ": 시군구 " + regions.size() + ", 읍면동 " + counts[0] + ", 리 " + counts[1]);
    }

    /** "읍면동:리,리 읍면동 …". [counts]에 읍면동·리 수를 더해요. */
    private static String join(TreeMap<String, TreeSet<String>> areas, int[] counts) {
        List<String> items = new ArrayList<>();
        for (Map.Entry<String, TreeSet<String>> area : areas.entrySet()) {
            items.add(area.getValue().isEmpty() ? area.getKey() : area.getKey() + ":" + String.join(",", area.getValue()));
            counts[0]++;
            counts[1] += area.getValue().size();
        }
        return String.join(" ", items);
    }

    /**
     * "시도 시군구 [일반구] 읍면동 [리]"를 [시도\t시군구[ 일반구], 읍면동, 리?]로 나눠요. 시도·시군구·일반구까지만 있는 줄과
     * 넣지 않을 줄은 null이에요.
     */
    static List<String> path(String name) {
        String[] parts = name.trim().replaceAll("\\([^)]*\\)", "").split(" +");
        String sido = CURRENT_SIDO.getOrDefault(parts[0], parts[0]);
        int at = 1;
        String region = "";
        if (!sido.equals("세종특별자치시")) {
            if (parts.length < 2 || !parts[1].matches(".+[시군구]")) return null;
            if (parts[0].endsWith("도") && BEFORE_METROPOLITAN.contains(parts[1])) return null;
            if (parts[0].equals("전라남도") && parts[1].equals("광주시")) return null;
            region = parts[1];
            at = 2;
            if (region.endsWith("시") && parts.length > 2 && parts[2].matches(".+구")) {
                region += " " + parts[2];
                at = 3;
            }
        }
        if (parts.length <= at || parts.length > at + 2) return null;
        List<String> result = new ArrayList<>();
        result.add(sido + "\t" + region);
        result.add(parts[at]);
        if (parts.length == at + 2) result.add(parts[at + 1]);
        return result;
    }

    private static byte[] firstEntry(byte[] zip, LocalDate[] date) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip), Charset.forName("MS949"))) {
            ZipEntry entry = in.getNextEntry();
            if (entry == null) throw new IOException("zip이 비어 있어요");
            date[0] = entry.getTimeLocal().toLocalDate();
            return in.readAllBytes();
        }
    }

    private static String sha256(byte[] data) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) sb.append(String.format("%02X", b));
        return sb.toString();
    }
}
