package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;

/**
 * No item id that has shipped is dropped (#2196). A saved stack of an unknown id makes the whole hold, strongbox, wreck
 * pack or find set that has it unreadable. {@code shipped-item-ids.txt} lists every id of ours that a world may hold:
 * each one is a registered item or an alias of one, and a new item adds its line.
 */
public class ShippedItemIdsTest {
    private static final String LIST = "/shipped-item-ids.txt";

    @GameTest
    public void everyShippedItemIdStillReadsAndEveryItemIsListed(GameTestHelper helper) {
        List<String> shipped = shipped();
        List<String> lost = shipped.stream()
                .filter(id ->
                        BuiltInRegistries.ITEM.getOptional(Identifier.parse(id)).isEmpty())
                .toList();
        expect(helper, lost.isEmpty(), "shipped ids that no longer read, alias them in RetiredItems: %s", lost);

        Set<String> unlisted = BuiltInRegistries.ITEM.keySet().stream()
                .filter(id -> id.getNamespace().equals(DeepCharter.MOD_ID))
                .map(Identifier::toString)
                .collect(Collectors.toCollection(TreeSet::new));
        shipped.forEach(unlisted::remove);
        expect(helper, unlisted.isEmpty(), "items to add to shipped-item-ids.txt: %s", unlisted);
        helper.succeed();
    }

    private static List<String> shipped() {
        try (InputStream stream = Objects.requireNonNull(ShippedItemIdsTest.class.getResourceAsStream(LIST), LIST);
                BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            return reader.lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
