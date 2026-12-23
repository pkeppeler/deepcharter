package io.github.pkeppeler.deepcharter.test.support.balance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The curve the user picked, as the ranges of {@code balance/targets.txt}: when the typical solo pilot should have each
 * upgrade, in minutes after the first pod reaches layer 1. A line is one of
 *
 * <pre>
 * drill 2: 30 to 45 min
 * drill 2: 30 to 45 min, until #2267
 * drill 2: free, why it needs no range
 * </pre>
 *
 * <p>{@code until} lets today's game miss a range while an open issue is there to put it right.
 */
public final class Targets {
    private static final Pattern LINE =
            Pattern.compile("(.+?): (?:(\\d+) to (\\d+) min(, until #\\d+)?|free, (.{10,}))");

    private Targets() {}

    /**
     * What is wrong with the balance, a sentence each: an upgrade outside its range, one with no line, and a line that
     * no longer says anything true.
     *
     * @param minutes the minutes at which each upgrade is bought, by its name in the snapshot
     */
    public static List<String> problems(List<String> lines, Map<String, Integer> minutes) {
        List<String> problems = new ArrayList<>();
        Map<String, Matcher> targets = new LinkedHashMap<>();
        for (String line : lines) {
            Matcher target = LINE.matcher(line);
            if (!target.matches()) {
                problems.add("'%s' is not a target: write '<upgrade>: <from> to <to> min', or '<upgrade>: free, <why>'"
                        .formatted(line));
            } else if (targets.put(target.group(1), target) != null) {
                problems.add("%s has two targets".formatted(target.group(1)));
            }
        }
        minutes.forEach((upgrade, at) -> {
            Matcher target = targets.remove(upgrade);
            if (target == null) {
                problems.add(
                        "%s is bought at %d minutes and has no target: ask the user when a player should have it, and add '%s: <from> to <to> min'"
                                .formatted(upgrade, at, upgrade));
            } else if (target.group(2) != null) {
                int from = Integer.parseInt(target.group(2));
                int to = Integer.parseInt(target.group(3));
                boolean inside = at >= from && at <= to;
                boolean excused = target.group(4) != null;
                if (!inside && !excused) {
                    problems.add("%s is bought at %d minutes, too %s: its target is %d to %d"
                            .formatted(upgrade, at, at < from ? "early" : "late", from, to));
                } else if (inside && excused) {
                    problems.add("%s is bought at %d minutes, inside its target of %d to %d: delete '%s'"
                            .formatted(upgrade, at, from, to, target.group(4)));
                }
            }
        });
        targets.keySet()
                .forEach(upgrade -> problems.add("%s has a target and no built pod can buy it".formatted(upgrade)));
        return problems;
    }
}
