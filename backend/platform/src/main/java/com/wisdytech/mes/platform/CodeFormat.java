package com.wisdytech.mes.platform;

import java.time.LocalTime;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 编码的格式：由几段拼起来，例如 固定文本 QMS + 日期 20261116 + 流水号 0001，每段后面可以加分隔符。
 * 第一版支持三种段：固定文本、日期、流水号（以后再加日期代码、变量、校验位等）。
 *
 * @param dayStart 换日时间（工厂时区），例如 07:00 表示早上 7 点以前生产的还算前一天（夜班跨零点）。
 *                 日期段和"每天归零"都按它算。为空表示零点换日
 * @param segments 各段，按顺序拼接；必须有且只有一个流水号段（这样编号才不会重复）
 */
public record CodeFormat(String dayStart, List<Segment> segments) {

    /** 日期段可以用的格式 */
    public static final List<String> DATE_PATTERNS = List.of("yyyyMMdd", "yyMMdd", "yyyyMM", "yyMM", "yyyy", "yy", "MMdd");
    private static final Pattern TEXT = Pattern.compile("^[A-Za-z0-9]{1,20}$");
    private static final Pattern SEPARATOR = Pattern.compile("^[-_./]?$");

    public enum SegmentType { TEXT, DATE, SERIAL }

    /** 流水号什么时候从头开始（按生产日计算） */
    public enum Reset { NEVER, DAILY, MONTHLY, YEARLY }

    /**
     * 一段。不同类型用到的字段不同：固定文本用 {@code text}；日期用 {@code pattern}；
     * 流水号用 {@code length}（位数，不足补 0）、{@code start}（起始值）、{@code reset}（归零周期）。
     *
     * @param separator 这一段后面的分隔符：- _ . / 或者不加（最后一段的分隔符不会出现）
     */
    public record Segment(SegmentType type, String text, String pattern, Integer length, Integer start, Reset reset,
                          String separator) {

        public static Segment text(String text) {
            return new Segment(SegmentType.TEXT, text, null, null, null, null, "");
        }

        public static Segment date(String pattern) {
            return new Segment(SegmentType.DATE, null, pattern, null, null, null, "");
        }

        public static Segment serial(int length, int start, Reset reset) {
            return new Segment(SegmentType.SERIAL, null, null, length, start, reset, "");
        }

        public Segment withSeparator(String separator) {
            return new Segment(type, text, pattern, length, start, reset, separator);
        }
    }

    public static CodeFormat of(Segment... segments) {
        return new CodeFormat(null, List.of(segments));
    }

    /** 不合法时抛出 {@link BusinessException}，提示具体哪里不对。 */
    public void validate() {
        if (dayStart != null && !dayStart.isBlank()) {
            try {
                LocalTime.parse(dayStart);
            } catch (RuntimeException e) {
                throw new BusinessException("platform.codeRule.badDayStart", dayStart);
            }
        }
        if (segments == null || segments.isEmpty() || segments.size() > 10) {
            throw new BusinessException("platform.codeRule.badSegments");
        }
        long serials = segments.stream().filter(s -> s.type() == SegmentType.SERIAL).count();
        if (serials != 1) {
            throw new BusinessException("platform.codeRule.oneSerial");
        }
        for (Segment s : segments) {
            if (s.type() == null || (s.separator() != null && !SEPARATOR.matcher(s.separator()).matches())) {
                throw new BusinessException("platform.codeRule.badSegments");
            }
            switch (s.type()) {
                case TEXT -> {
                    if (s.text() == null || !TEXT.matcher(s.text()).matches()) {
                        throw new BusinessException("platform.codeRule.badText");
                    }
                }
                case DATE -> {
                    if (!DATE_PATTERNS.contains(s.pattern())) {
                        throw new BusinessException("platform.codeRule.badDatePattern", String.valueOf(s.pattern()));
                    }
                }
                case SERIAL -> {
                    if (s.length() == null || s.length() < 1 || s.length() > 12 || s.reset() == null
                            || s.start() == null || s.start() < 0 || s.start() >= Math.pow(10, s.length())) {
                        throw new BusinessException("platform.codeRule.badSerial");
                    }
                }
            }
        }
    }

    public Segment serial() {
        return segments.stream().filter(s -> s.type() == SegmentType.SERIAL).findFirst().orElseThrow();
    }
}
