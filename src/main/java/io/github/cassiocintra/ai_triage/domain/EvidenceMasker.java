package io.github.cassiocintra.ai_triage.domain;

import java.util.List;
import java.util.regex.Pattern;

public final class EvidenceMasker {

    private static final String KEYWORDS =
            "password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|credential";

    private static final List<Mask> MASKS = List.of(
            mask("-----BEGIN [A-Z ]*PRIVATE KEY-----[^-]*(?:-----END [A-Z ]*PRIVATE KEY-----)?", "***"),
            mask("\\beyJ[\\w-]{1,4000}+\\.[\\w-]+(?:\\.[\\w-]*)?", "***"),
            mask("(?i)(authorization[\"']?[ \\t]*[:=][ \\t]*[\"']?(?:(?:bearer|basic)[ \\t]+)?)[^\\s\"',]+", "$1***"),
            mask("(?i)(\\bbearer[ \\t]+)[\\w.~+/=-]{8,}", "$1***"),
            mask("://[^\\s/]{1,300}@", "://***@"),
            mask("(/invites/)[^/\\s\\],?\"]+", "$1***"),
            mask("(?i)((?:" + KEYWORDS + ")(?!\\w{0,60}(?:exception|error))[\\w.-]{0,60}+[\"']?[ \\t]*[:=][ \\t]*)"
                    + "(?!<set to)(?:\"[^\"\\n]*\"|'[^'\\n]*'|[^\\s,;&\"'}\\])]+)", "$1***"));

    private EvidenceMasker() {}

    public static String mask(String evidence) {
        var masked = evidence;
        for (var mask : MASKS) {
            masked = mask.pattern().matcher(masked).replaceAll(mask.replacement());
        }
        return masked;
    }

    private static Mask mask(String regex, String replacement) {
        return new Mask(Pattern.compile(regex), replacement);
    }

    private record Mask(Pattern pattern, String replacement) {}
}
