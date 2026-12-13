package com.effortdev.youthpolicybot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 지역 이름 → policy_region.zip_cd(법정동코드 앞 5자리) 패턴.
 * 원본: 행정표준코드관리시스템(code.go.kr) 법정동코드 전체자료 중 현존 코드, 리 단위 제외.
 */
@Component
public class RegionCodes {

    private static final String RESOURCE = "region/legal-dong-codes.tsv";

    /** 시도 약칭·옛 이름 → 시도코드 2자리. 광주·전남은 전남광주통합특별시(12)로 통합됐다. */
    private static final Map<String, String> SIDO_ALIASES = Map.ofEntries(
            Map.entry("서울", "11"), Map.entry("부산", "26"), Map.entry("대구", "27"), Map.entry("인천", "28"),
            Map.entry("대전", "30"), Map.entry("울산", "31"), Map.entry("세종", "36"), Map.entry("경기", "41"),
            Map.entry("충북", "43"), Map.entry("충남", "44"), Map.entry("경북", "47"), Map.entry("경남", "48"),
            Map.entry("제주", "50"), Map.entry("제주도", "50"), Map.entry("강원", "51"), Map.entry("강원도", "51"),
            Map.entry("전북", "52"), Map.entry("전라북도", "52"), Map.entry("광주", "12"), Map.entry("광주광역시", "12"),
            Map.entry("전남", "12"), Map.entry("전라남도", "12"));

    /** 법정동 표로는 하나로 정해지지 않는 생활권 이름. 필요할 때만 추가한다. */
    private static final Map<String, Set<String>> NEIGHBORHOOD_ALIASES = Map.of(
            "평촌", Set.of("41173"),
            "범계", Set.of("41173"),
            "일산", Set.of("41285", "41287"));

    private final Map<String, String> sidoNames = new HashMap<>();
    private final Map<String, String> sigunguNames = new HashMap<>();
    private final Map<String, String> parents = new HashMap<>();
    private final Map<String, List<Entity>> sidoIndex = new HashMap<>();
    private final Map<String, List<Entity>> sigunguIndex = new HashMap<>();
    private final Map<String, List<Entity>> dongIndex = new HashMap<>();

    public record Resolution(List<String> patterns, String label, String problem) {
        static Resolution fail(String problem) {
            return new Resolution(List.of(), null, problem);
        }
    }

    /** 이름 하나가 가리키는 대상. wholeSido면 시도 전체, 아니면 codes(5자리)의 합집합. */
    private record Entity(String sido, Set<String> codes, boolean wholeSido) {
    }

    public RegionCodes() {
        List<String[]> rows = load();
        for (String[] r : rows) {
            String code = r[0];
            String[] tokens = r[1].split(" ");
            if (code.substring(5).equals("00000") && tokens.length == 1) {
                sidoNames.putIfAbsent(code.substring(0, 2), r[1]);
            } else if (code.substring(5).equals("00000")) {
                sigunguNames.put(code.substring(0, 5), r[1]);
            }
        }
        sidoNames.forEach((sido, name) -> index(sidoIndex, name, new Entity(sido, Set.of(), true)));
        SIDO_ALIASES.forEach((alias, sido) -> index(sidoIndex, alias, new Entity(sido, Set.of(), true)));

        sigunguNames.forEach((code, name) -> {
            Set<String> codes = new TreeSet<>();
            sigunguNames.forEach((other, otherName) -> {
                if (other.equals(code) || otherName.startsWith(name + " ")) {
                    codes.add(other);
                }
                if (name.startsWith(otherName + " ")) {
                    parents.put(code, other);
                }
            });
            indexWithSuffixStripped(sigunguIndex, lastToken(name), "시군구", new Entity(code.substring(0, 2), codes, false));
        });
        for (String[] r : rows) {
            String code = r[0];
            if (!code.substring(5, 8).equals("000") && sigunguNames.containsKey(code.substring(0, 5))) {
                indexWithSuffixStripped(dongIndex, lastToken(r[1]), "동읍면",
                        new Entity(code.substring(0, 2), Set.of(code.substring(0, 5)), false));
            }
        }
    }

    public Resolution resolve(String text) {
        if (text == null || text.isBlank()) {
            return Resolution.fail("지역이 비어 있어요");
        }
        List<List<Entity>> perToken = new ArrayList<>();
        for (String token : text.trim().split("\\s+")) {
            List<Entity> candidates = candidates(stripParticle(token));
            if (!candidates.isEmpty()) {
                perToken.add(candidates);
            }
        }
        if (perToken.isEmpty()) {
            return Resolution.fail("'" + text + "'을(를) 지역 표에서 찾지 못했어요");
        }

        // 시도가 하나로 정해지는 이름이 있으면 그 시도로 다른 이름의 후보를 좁힌다 ("경기 광주", "광주 광산구").
        Set<String> pinned = perToken.stream().map(RegionCodes::sidos).filter(s -> s.size() == 1)
                .flatMap(Set::stream).collect(Collectors.toSet());
        if (pinned.size() > 1) {
            return Resolution.fail("'" + text + "'에 서로 다른 시도가 섞여 있어요");
        }
        Set<String> codes = null;
        String sido = null;
        for (List<Entity> candidates : perToken) {
            List<Entity> narrowed = candidates.stream()
                    .filter(e -> pinned.isEmpty() || pinned.contains(e.sido())).toList();
            if (narrowed.isEmpty()) {
                return Resolution.fail("'" + text + "'을(를) 지역 표에서 찾지 못했어요");
            }
            if (sidos(narrowed).size() > 1) {
                return Resolution.fail("'" + text + "'은(는) 여러 지역에 있어요");
            }
            sido = narrowed.getFirst().sido();
            if (narrowed.stream().anyMatch(Entity::wholeSido)) {
                continue; // "제주"처럼 시도 이름이면서 그 시도의 시 이름이면 넓은 쪽(시도 전체)으로 본다
            }
            Set<String> specific = narrowed.stream().filter(e -> !e.wholeSido())
                    .flatMap(e -> e.codes().stream()).collect(Collectors.toCollection(TreeSet::new));
            if (!specific.isEmpty()) {
                codes = codes == null ? specific : intersect(codes, specific);
            }
        }
        if (codes == null) {
            return new Resolution(List.of(sido + "%"), sidoNames.get(sido), null);
        }
        if (codes.isEmpty()) {
            return Resolution.fail("'" + text + "'을(를) 지역 표에서 찾지 못했어요");
        }
        // 정책 쪽 지역이 상위 단위(시 41170, 시도 41000)로 등록된 경우도 맞도록 상위 코드를 함께 넣는다.
        Set<String> patterns = new LinkedHashSet<>(codes);
        codes.forEach(c -> {
            if (parents.containsKey(c)) {
                patterns.add(parents.get(c));
            }
        });
        patterns.add(sido + "000");
        return new Resolution(List.copyOf(patterns), commonPrefix(codes), null);
    }

    /**
     * 규칙 기반 추출(실험 4): 질문에서 지역 표에 있는 이름이 연달아 나오는 첫 구간을 원문 그대로 돌려준다.
     * 동·읍·면은 "수내동"처럼 끝 글자까지 쓴 경우만 인정한다 ("중앙" 같은 일반 단어 오인 방지).
     */
    // ponytail: "영광", "고령"처럼 지명과 같은 일반 단어도 지역으로 잡힌다. 평가에서 문제가 되면 제외 목록 추가.
    public @Nullable String find(String message) {
        List<String> run = new ArrayList<>();
        for (String token : message.trim().split("\\s+")) {
            String name = stripParticle(token);
            boolean dongOk = name.endsWith("동") || name.endsWith("읍") || name.endsWith("면");
            boolean isRegion = NEIGHBORHOOD_ALIASES.containsKey(name) || sidoIndex.containsKey(name)
                    || sigunguIndex.containsKey(name) || (dongOk && dongIndex.containsKey(name));
            if (isRegion) {
                run.add(name);
            } else if (!run.isEmpty()) {
                break;
            }
        }
        return run.isEmpty() ? null : String.join(" ", run);
    }

    /** 시도 이름(정식 이름·약칭)이면 시도코드 2자리, 중앙부처 등 그 밖의 이름이면 null. */
    public @Nullable String sidoCode(@Nullable String name) {
        List<Entity> found = name == null ? null : sidoIndex.get(name.strip());
        return found == null ? null : found.getFirst().sido();
    }

    /** 사용자가 지역을 말했고(userPatterns, 한 시도 안의 코드) 등록 기관 시도가 그 시도와 다를 때만 true. */
    public boolean differentSido(@Nullable String registrar, List<String> userPatterns) {
        String sido = sidoCode(registrar);
        return sido != null && !userPatterns.isEmpty() && !userPatterns.getFirst().startsWith(sido);
    }

    /** 생활권 별칭 > 시도·시군구 > 동읍면 순. 위 단계에서 찾으면 아래는 보지 않는다. */
    private List<Entity> candidates(String token) {
        Set<String> alias = NEIGHBORHOOD_ALIASES.get(token);
        if (alias != null) {
            return List.of(new Entity(alias.iterator().next().substring(0, 2), alias, false));
        }
        List<Entity> found = new ArrayList<>(sidoIndex.getOrDefault(token, List.of()));
        found.addAll(sigunguIndex.getOrDefault(token, List.of()));
        return found.isEmpty() ? dongIndex.getOrDefault(token, List.of()) : found;
    }

    private String commonPrefix(Set<String> codes) {
        List<String[]> names = codes.stream().map(c -> sigunguNames.get(c).split(" ")).toList();
        List<String> prefix = new ArrayList<>();
        for (int i = 0; i < names.getFirst().length; i++) {
            String token = names.getFirst()[i];
            int idx = i;
            if (!names.stream().allMatch(n -> n.length > idx && n[idx].equals(token))) {
                break;
            }
            prefix.add(token);
        }
        return String.join(" ", prefix);
    }

    private static Set<String> sidos(List<Entity> entities) {
        return entities.stream().map(Entity::sido).collect(Collectors.toSet());
    }

    private static Set<String> intersect(Set<String> a, Set<String> b) {
        Set<String> result = new TreeSet<>(a);
        result.retainAll(b);
        return result;
    }

    private static String stripParticle(String token) {
        for (String particle : List.of("에서", "에")) {
            if (token.length() > particle.length() + 1 && token.endsWith(particle)) {
                return token.substring(0, token.length() - particle.length());
            }
        }
        return token;
    }

    private static String lastToken(String name) {
        return name.substring(name.lastIndexOf(' ') + 1);
    }

    /** "안양시"와 "안양"을 둘 다 키로 쓴다. 떼고 한 글자만 남으면("중구"→"중") 떼지 않는다. */
    private static void indexWithSuffixStripped(Map<String, List<Entity>> index, String name, String suffixes, Entity e) {
        index(index, name, e);
        if (name.length() > 2 && suffixes.indexOf(name.charAt(name.length() - 1)) >= 0) {
            index(index, name.substring(0, name.length() - 1), e);
        }
    }

    private static void index(Map<String, List<Entity>> index, String key, Entity e) {
        List<Entity> list = index.computeIfAbsent(key, k -> new ArrayList<>());
        if (!list.contains(e)) {
            list.add(e);
        }
    }

    private static List<String[]> load() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource(RESOURCE).getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines().skip(1).map(line -> line.split("\t")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("지역 코드 파일을 읽지 못했습니다: " + RESOURCE, e);
        }
    }
}
