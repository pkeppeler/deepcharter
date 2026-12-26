package io.github.pkeppeler.deepcharter.test;

import com.google.common.base.Splitter;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreen;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.TerminalTestTypes;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * #1769: every line the mod sends to the action bar fits it at the narrowest GUI. The vanilla action bar draws one
 * centred, unwrapped line, so a longer one loses both ends, and with them the cause or the fix. The lines are those
 * listed in {@code action-bar-lines.txt}, which {@code tools/tests/test_action_bar_lines.py} keeps equal to the sends
 * in the code, each with arguments as wide as the game passes. The test measures each with the game's font and fails
 * listing every line that does not fit.
 */
public class ActionBarFitClientTest implements FabricClientGameTest {
    /**
     * The narrowest GUI is 320 wide: the automatic scale is the largest that leaves the GUI at least 320 by 240, and
     * the option offers no larger one. The action bar's backdrop reaches 2 pixels past the text on each side.
     */
    private static final int FITS = 320 - 2 * 2;

    private static final String LIST = "/action-bar-lines.txt";
    private static final Splitter PARTS = Splitter.on('+');
    private static final Splitter ARGUMENTS = Splitter.on('|').trimResults();
    private static final Pattern ARGUMENT = Pattern.compile("%(?:(\\d+)\\$)?[sd]");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems =
                new ArrayList<>(context.computeOnClient(client -> problems(client, ActionBarFitClientTest::barFit)));
        // #2431: a terminal's page shows the line its press was refused with, so each line fits its room there too,
        // at the narrowest GUI, the default window and GUI scale 1.
        TerminalView pump = new TerminalView(
                BlockPos.ZERO, TerminalTestTypes.OPEN.id(), Optional.empty(), List.of(), PodChoice.NONE);
        context.setScreen(() -> new TerminalScreen(pump));
        for (int[] size : new int[][] {{320, 240}, {427, 240}, {854, 480}}) {
            problems.addAll(context.computeOnClient(client -> {
                TerminalScreen page = ClientSession.screen(client, TerminalScreen.class);
                page.resize(size[0], size[1]);
                List<String> found = new ArrayList<>(problems(client, page::refusalFit));
                // #2587: the reserve tank's page line, which has no shorter form to fall back to.
                Component packed = Component.translatable(
                        "message.deepcharter.terminal.packed",
                        Component.translatable("item.deepcharter.reserve_fuel_tank"),
                        2304);
                tooWide(
                                "the reserve tank's page",
                                Component.translatable("message.deepcharter.fuel.reserve_bought_page", packed),
                                page::refusalFit)
                        .ifPresent(found::add);
                Component mined = Component.translatable("item.deepcharter.fossil_hind_limb");
                Component them = Component.translatable("screen.deepcharter.pad.carries_them", "W".repeat(16), mined);
                for (Component line : List.of(
                        Component.translatable("screen.deepcharter.pad.carries_you", mined),
                        them,
                        Component.translatable("screen.deepcharter.pad.carries_more", them, 2))) {
                    tooWide("the pads' page", line, page::refusalFit).ifPresent(found::add);
                }
                return found.stream()
                        .map(problem -> size[0] + " x " + size[1] + ": " + problem)
                        .toList();
            }));
        }
        context.setScreen(() -> null);
        if (!problems.isEmpty()) {
            throw new AssertionError(
                    problems.size() + " action-bar lines do not fit:\n  " + String.join("\n  ", problems));
        }
    }

    private static List<String> problems(Minecraft client, Function<Component, TextFit> fit) {
        List<String> problems = new ArrayList<>();
        for (Listed line : lines(client, problems)) {
            tooWide(line.name(), line.text(), fit).ifPresent(problems::add);
        }
        return problems;
    }

    /** A line of the list, built with its arguments, and the key or entry it is named by. */
    record Listed(String name, Component text) {}

    /** Every line of the list as the game would send it; what cannot be built goes in {@code problems}. */
    static List<Listed> lines(Minecraft client, List<String> problems) {
        JsonObject lang = lang(client);
        List<String[]> lines =
                listLines().stream().map(line -> line.split("\\s+", 2)).toList();
        // A key with a line of its own, alone or in a composite, takes that line's arguments, not its glob's.
        Set<String> ownLine = lines.stream()
                .flatMap(fields -> PARTS.splitToStream(fields[0]))
                .filter(part -> !part.contains("*"))
                .collect(Collectors.toSet());
        List<Listed> built = new ArrayList<>();
        for (String[] fields : lines) {
            List<Component> arguments = fields.length < 2
                    ? List.of()
                    : ARGUMENTS
                            .splitToStream(fields[1])
                            .map(ActionBarFitClientTest::argument)
                            .toList();
            if (fields[0].contains("+")) {
                composite(lang, fields[0], arguments, problems).ifPresent(built::add);
                continue;
            }
            String entry = fields[0];
            List<String> matched = lang.keySet().stream()
                    .filter(glob(entry).asMatchPredicate())
                    .sorted()
                    .toList();
            if (matched.isEmpty()) {
                problems.add(entry + ": no lang key");
            }
            List<String> keys = entry.contains("*")
                    ? matched.stream().filter(key -> !ownLine.contains(key)).toList()
                    : matched;
            for (String key : keys) {
                int needed = argumentsNeeded(lang.get(key).getAsString());
                if (needed > arguments.size()) {
                    problems.add(key + ": takes " + needed + " arguments, the list gives " + arguments.size());
                    continue;
                }
                built.add(new Listed(key, Component.translatable(key, arguments.toArray())));
            }
        }
        return built;
    }

    /** The keys an entry names: itself, or with each {@code *} standing for any run of characters. */
    private static Pattern glob(String entry) {
        return Pattern.compile(
                Arrays.stream(entry.split("\\*", -1)).map(Pattern::quote).collect(Collectors.joining(".*")));
    }

    /** {@code a+b+c}: {@code b} and {@code c} appended to {@code a}, each taking the next arguments it needs. */
    private static Optional<Listed> composite(
            JsonObject lang, String entry, List<Component> arguments, List<String> problems) {
        MutableComponent text = Component.empty();
        int next = 0;
        for (String key : PARTS.split(entry)) {
            if (!lang.has(key)) {
                problems.add(entry + ": no lang key " + key);
                return Optional.empty();
            }
            int needed = argumentsNeeded(lang.get(key).getAsString());
            if (next + needed > arguments.size()) {
                problems.add(entry + ": its keys take more arguments than the list gives");
                return Optional.empty();
            }
            text.append(Component.translatable(
                    key, arguments.subList(next, next + needed).toArray()));
            next += needed;
        }
        return Optional.of(new Listed(entry, text));
    }

    private static TextFit barFit(Component text) {
        return new TextFit(Minecraft.getInstance().font.width(text) - FITS, "the bar's " + FITS + " px");
    }

    private static Optional<String> tooWide(String name, Component text, Function<Component, TextFit> fit) {
        TextFit fits = fit.apply(text);
        return fits.over() > 0
                ? Optional.of(name + ": " + fits.over() + " px over " + fits.room() + ": \"" + text.getString() + "\"")
                : Optional.empty();
    }

    /** {@code @<key>} is that line translated, as the code passes a name; anything else is literal text. */
    private static Component argument(String field) {
        return field.startsWith("@") ? Component.translatable(field.substring(1)) : Component.literal(field);
    }

    private static int argumentsNeeded(String value) {
        int needed = 0;
        int next = 0;
        Matcher matcher = ARGUMENT.matcher(value);
        while (matcher.find()) {
            next++;
            needed = Math.max(needed, matcher.group(1) == null ? next : Integer.parseInt(matcher.group(1)));
        }
        return needed;
    }

    private static List<String> listLines() {
        try (InputStream in = Objects.requireNonNull(
                ActionBarFitClientTest.class.getResourceAsStream(LIST), LIST + " on the gametest classpath")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        } catch (IOException e) {
            throw new AssertionError("cannot read " + LIST, e);
        }
    }

    private static JsonObject lang(Minecraft client) {
        Resource resource = client.getResourceManager()
                .getResource(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lang/en_us.json"))
                .orElseThrow(() -> new AssertionError("the mod's en_us lang file is not loaded"));
        try (Reader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException e) {
            throw new AssertionError("cannot read the mod's en_us lang file", e);
        }
    }
}
