package io.github.pkeppeler.deepcharter.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * #1769: every line the mod sends to the action bar fits it at the narrowest GUI. The vanilla action bar draws one centred,
 * unwrapped line, so a longer one loses both ends, and with them the cause or the fix. The lines are those listed in
 * {@code action-bar-lines.txt}, which {@code tools/tests/test_action_bar_lines.py} keeps equal to the sends in the code, each
 * with arguments as wide as the game passes. The test measures each with the game's font and fails listing every line
 * that does not fit.
 */
public class ActionBarFitClientTest implements FabricClientGameTest {
    /**
     * The narrowest GUI is 320 wide: the automatic scale is the largest that leaves the GUI at least 320 by 240, and the
     * option offers no larger one. The action bar's backdrop reaches 2 pixels past the text on each side.
     */
    static final int FITS = 320 - 2 * 2;

    private static final String LIST = "/action-bar-lines.txt";
    private static final Pattern ARGUMENT = Pattern.compile("%(?:(\\d+)\\$)?[sd]");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = context.computeOnClient(ActionBarFitClientTest::problems);
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " action-bar lines do not fit " + FITS + " GUI pixels:\n  "
                    + String.join("\n  ", problems));
        }
    }

    private static List<String> problems(Minecraft client) {
        JsonObject lang = lang(client);
        List<String> problems = new ArrayList<>();
        for (String line : listLines()) {
            String[] fields = line.split("\\s+", 2);
            String entry = fields[0];
            List<Component> arguments = fields.length < 2
                    ? List.of()
                    : Arrays.stream(fields[1].split("\\s+\\|\\s+"))
                            .map(ActionBarFitClientTest::argument)
                            .toList();
            List<String> keys = lang.keySet().stream()
                    .filter(key -> entry.endsWith("*")
                            ? key.startsWith(entry.substring(0, entry.length() - 1))
                            : key.equals(entry))
                    .sorted()
                    .toList();
            if (keys.isEmpty()) {
                problems.add(entry + ": no lang key");
            }
            for (String key : keys) {
                int needed = argumentsNeeded(lang.get(key).getAsString());
                if (needed > arguments.size()) {
                    problems.add(key + ": takes " + needed + " arguments, the list gives " + arguments.size());
                    continue;
                }
                Component text = Component.translatable(key, arguments.toArray());
                int width = client.font.width(text);
                if (width > FITS) {
                    problems.add(key + ": " + width + " px, " + (width - FITS) + " over: \"" + text.getString() + "\"");
                }
            }
        }
        return problems;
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
