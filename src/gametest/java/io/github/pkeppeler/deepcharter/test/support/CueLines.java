package io.github.pkeppeler.deepcharter.test.support;

import java.util.Arrays;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Reads the in-reach cue's lines (#1880) as a mock player received them. */
public final class CueLines {
    private CueLines() {}

    public static String keyOf(Component line) {
        return line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }

    public static long told(List<Component> lines, String key) {
        return lines.stream().filter(line -> keyOf(line).equals(key)).count();
    }

    /** The short-name keys in each list argument of a cue line, in order. A list of one name is that name. */
    public static List<List<String>> names(Component line) {
        return Arrays.stream(((TranslatableContents) line.getContents()).getArgs())
                .map(arg -> {
                    if (!(arg instanceof Component list)) {
                        return List.<String>of();
                    }
                    if (!keyOf(list).isEmpty()) {
                        return List.of(keyOf(list));
                    }
                    return list.getSiblings().stream()
                            .map(CueLines::keyOf)
                            .filter(key -> !key.isEmpty())
                            .toList();
                })
                .toList();
    }
}
