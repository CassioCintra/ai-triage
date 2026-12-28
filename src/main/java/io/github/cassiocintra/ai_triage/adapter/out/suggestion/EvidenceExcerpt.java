package io.github.cassiocintra.ai_triage.adapter.out.suggestion;

import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

record EvidenceExcerpt(List<String> lines) {

    static final int MAX_LENGTH = 8_000;
    private static final int MAX_ERRORS_LENGTH = MAX_LENGTH * 2 / 3;
    private static final int MAX_LINE_LENGTH = 500;
    private static final int NUMBERING_LENGTH = 7;
    private static final Pattern STACK_FRAME = Pattern.compile("at [\\w$.@/<>-]{1,500}\\(.*|\\.\\.\\. \\d{1,9} more");
    private static final Pattern ERROR = Pattern.compile(
            "(?i)error|exception|caused by|fail|fatal|warn|refused|denied|not found|unable|killed|reason:|exit code");

    static EvidenceExcerpt of(String evidence) {
        var lines = evidence.lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty() && !STACK_FRAME.matcher(line).matches())
                .map(line -> line.length() <= MAX_LINE_LENGTH ? line : line.substring(0, MAX_LINE_LENGTH))
                .distinct()
                .toList();
        return new EvidenceExcerpt(withinLimit(lines));
    }

    String numbered() {
        return IntStream.range(0, lines.size())
                .mapToObj(index -> (index + 1) + ": " + lines.get(index))
                .collect(Collectors.joining("\n"));
    }

    Optional<String> line(int number) {
        return number >= 1 && number <= lines.size() ? Optional.of(lines.get(number - 1)) : Optional.empty();
    }

    private static List<String> withinLimit(List<String> lines) {
        var selected = new TreeSet<Integer>();
        var length = 0;
        for (var index = 0; index < lines.size(); index++) {
            if (!ERROR.matcher(lines.get(index)).find()) continue;
            if (length + lengthOf(lines.get(index)) > MAX_ERRORS_LENGTH) break;
            length += lengthOf(lines.get(index));
            selected.add(index);
        }
        for (var index = lines.size() - 1; index >= 0; index--) {
            if (selected.contains(index)) continue;
            if (length + lengthOf(lines.get(index)) > MAX_LENGTH) break;
            length += lengthOf(lines.get(index));
            selected.add(index);
        }
        return selected.stream().map(lines::get).toList();
    }

    private static int lengthOf(String line) {
        return line.length() + NUMBERING_LENGTH;
    }
}
