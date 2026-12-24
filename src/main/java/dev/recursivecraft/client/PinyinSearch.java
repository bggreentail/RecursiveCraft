package dev.recursivecraft.client;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;

/** Cached name index supporting Chinese text, full pinyin and pinyin initials. */
public final class PinyinSearch {
    private static final Map<String, SearchTerms> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, String> ID_CACHE = new ConcurrentHashMap<>();
    private static final HanyuPinyinOutputFormat FORMAT = format();

    private PinyinSearch() {
    }
    /** Snapshot builders prepare transliterations before interactive queries. */
    public static void prepareName(String displayName) {
        CACHE.computeIfAbsent(displayName == null ? "" : displayName, PinyinSearch::index);
    }
    public static String fullPinyin(String displayName) {
        return CACHE.computeIfAbsent(displayName == null ? "" : displayName, PinyinSearch::index).fullPinyin();
    }
    /** Normalize a shared query once before matching thousands of condition names. */
    public static String prepareQuery(String query){return normalize(query);}
    public static boolean matchesPreparedName(String displayName,String needle){
        if(needle.isEmpty())return true;
        var terms=CACHE.computeIfAbsent(displayName==null?"":displayName,PinyinSearch::index);
        return terms.literal().contains(needle)||terms.fullPinyin().contains(needle)||terms.initials().contains(needle);
    }

    public static boolean matches(String displayName, String resourceId, String query) {
        String needle = normalize(query);
        if (needle.isEmpty()) return true;
        SearchTerms terms = CACHE.computeIfAbsent(displayName == null ? "" : displayName,
                PinyinSearch::index);
        String id = ID_CACHE.computeIfAbsent(resourceId == null ? "" : resourceId,
                PinyinSearch::normalize);
        return terms.literal().contains(needle)
                || terms.fullPinyin().contains(needle)
                || terms.initials().contains(needle)
                || id.contains(needle);
    }

    public record Prepared(String literal,String pinyin,String initials,String id) {
        public boolean matches(String normalizedQuery) {
            return literal.contains(normalizedQuery)||pinyin.contains(normalizedQuery)
                    ||initials.contains(normalizedQuery)||id.contains(normalizedQuery);
        }
    }
    /** Immutable fields for frame-budgeted UI searches; query normalization happens once. */
    public static Prepared prepare(String name,String id) {
        var terms=CACHE.computeIfAbsent(name==null?"":name,PinyinSearch::index);
        return new Prepared(terms.literal(),terms.fullPinyin(),terms.initials(),
                ID_CACHE.computeIfAbsent(id==null?"":id,PinyinSearch::normalize));
    }

    private static SearchTerms index(String input) {
        String literal = normalize(input);
        StringBuilder full = new StringBuilder(literal.length() * 2);
        StringBuilder initials = new StringBuilder(literal.length());
        for (int offset = 0; offset < input.length();) {
            int codePoint = input.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint <= Character.MAX_VALUE) {
                try {
                    String[] readings = PinyinHelper.toHanyuPinyinStringArray((char) codePoint, FORMAT);
                    if (readings != null && readings.length > 0 && !readings[0].isBlank()) {
                        String reading = readings[0].toLowerCase(Locale.ROOT);
                        full.append(reading);
                        initials.append(reading.charAt(0));
                        continue;
                    }
                } catch (BadHanyuPinyinOutputFormatCombination ignored) {
                    // FORMAT is constant and valid; retain the literal character if a mod supplies odd text.
                }
            }
            if (Character.isLetterOrDigit(codePoint)) {
                String literalPoint = new String(Character.toChars(codePoint)).toLowerCase(Locale.ROOT);
                full.append(literalPoint);
                initials.append(literalPoint.charAt(0));
            }
        }
        return new SearchTerms(literal, normalize(full.toString()), normalize(initials.toString()));
    }

    private static String normalize(String input) {
        if (input == null) return "";
        String lower = input.toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder(lower.length());
        for (int offset = 0; offset < lower.length();) {
            int codePoint = lower.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint == 'ü') codePoint = 'v';
            if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN
                    || codePoint >= 'a' && codePoint <= 'z'
                    || codePoint >= '0' && codePoint <= '9'
                    || codePoint == '_' || codePoint == ':' || codePoint == '.'
                    || codePoint == '/' || codePoint == '-') {
                result.appendCodePoint(codePoint);
            }
        }
        return result.toString();
    }

    private static HanyuPinyinOutputFormat format() {
        HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
        format.setCaseType(HanyuPinyinCaseType.LOWERCASE);
        format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
        format.setVCharType(HanyuPinyinVCharType.WITH_V);
        return format;
    }

    private record SearchTerms(String literal, String fullPinyin, String initials) {
    }
}
