package io.github.pkeppeler.deepcharter.test.support.balance;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The committed files of {@code balance/}, at the root of the repo. A test compares what it worked out with the file,
 * or writes it when {@code tools/balance.sh} asks. A line that starts with {@code #} is a comment, and is kept.
 */
public final class BalanceFiles {
    public static final String CAVE_ORE = "cave-ore.txt";
    public static final String SNAPSHOT = "snapshot.txt";
    /** Every method where money moves, kept by hand. */
    public static final String MONEY_MOVES = "money-moves.txt";
    /** What a crew owns at each later start: a data file of the mod, so it lies with the mod's data (#2345). */
    public static final String STAGES = "start_stages.json";

    private static final String MOD_DATA = "src/main/resources/data/deepcharter";

    /** Set by {@code tools/balance.sh}: the names of the files to write and not compare, with commas. */
    private static final String WRITE = "deepcharter.balance.write";

    private static final String FOLDER = "balance";
    /** The most changed lines a failure prints. */
    private static final int MOST_SHOWN = 40;

    private BalanceFiles() {}

    /** The file's lines without comments and blank lines. */
    public static List<String> read(String name) {
        return all(name).stream()
                .filter(line -> !line.startsWith("#") && !line.isBlank())
                .toList();
    }

    /** True when {@code tools/balance.sh} asks for {@code name} to be written and not compared. */
    public static boolean writes(String name) {
        return List.of(System.getProperty(WRITE, "").split(",")).contains(name);
    }

    /** Why {@code lines} are not what the committed file says, line by line; empty when they are, or were written. */
    public static Optional<String> check(String name, List<String> lines) {
        if (writes(name)) {
            write(name, lines);
            return Optional.empty();
        }
        List<String> changes = diff(read(name), lines);
        if (changes.isEmpty()) {
            return Optional.empty();
        }
        String shown = String.join("\n  ", changes.subList(0, Math.min(MOST_SHOWN, changes.size())));
        String more = changes.size() > MOST_SHOWN ? "\n  and " + (changes.size() - MOST_SHOWN) + " more" : "";
        return Optional.of("the balance moved: this code does not give what " + name
                + " says (- committed, + now). If you meant it, run tools/balance.sh"
                + (name.equals(CAVE_ORE) ? " --survey" : "")
                + ", commit the file and say why on a"
                + " 'Balance change:' line of the PR.\n  " + shown + more);
    }

    /**
     * What changed, a fact at a time: its line in {@code before} ({@code -}) and then in {@code now} ({@code +}), in
     * the order of {@code before}, with the facts that are new last.
     */
    public static List<String> diff(List<String> before, List<String> now) {
        Map<String, String> left = new LinkedHashMap<>();
        now.forEach(line -> left.put(fact(line), line));
        List<String> changes = new ArrayList<>();
        for (String line : before) {
            String after = left.remove(fact(line));
            if (!line.equals(after)) {
                changes.add("- " + line);
                if (after != null) {
                    changes.add("+ " + after);
                }
            }
        }
        left.values().forEach(line -> changes.add("+ " + line));
        if (changes.isEmpty() && !before.equals(now)) {
            changes.add("the lines are the same but their order or number is not");
        }
        return changes;
    }

    /**
     * What a line is about: the words before its colon, or before its last word when it has none. A single word,
     * such as a brace, is about itself.
     */
    private static String fact(String line) {
        int colon = line.indexOf(':');
        int end = colon >= 0 ? colon : line.lastIndexOf(' ');
        return end > 0 ? line.substring(0, end) : line;
    }

    private static Path file(String name) {
        Path balance = folder();
        return name.equals(STAGES) ? balance.resolveSibling(MOD_DATA).resolve(name) : balance.resolve(name);
    }

    private static void write(String name, List<String> lines) {
        List<String> out = new ArrayList<>(
                all(name).stream().takeWhile(line -> line.startsWith("#")).toList());
        out.addAll(lines);
        try {
            Files.write(file(name), out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> all(String name) {
        Path file = file(name);
        try {
            return Files.isRegularFile(file) ? Files.readAllLines(file) : List.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Game tests run in a folder under the repo, so walk up to it. */
    private static Path folder() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("settings.gradle.kts")) && Files.isDirectory(dir.resolve(FOLDER))) {
                return dir.resolve(FOLDER);
            }
        }
        throw new IllegalStateException(
                "no " + FOLDER + " folder above " + Path.of("").toAbsolutePath());
    }
}
