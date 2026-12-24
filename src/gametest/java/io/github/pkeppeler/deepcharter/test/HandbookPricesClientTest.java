package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.test.support.balance.Entries;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.resources.Identifier;

/** Each handbook page that quotes a price quotes the one that is charged (#2315). */
public class HandbookPricesClientTest implements FabricClientGameTest {
    /** A page, and the entry whose price it quotes. */
    private record Quote(String chapter, int part, String entry) {}

    private static final List<Quote> QUOTES = List.of(
            new Quote("welcome", 3, "restore/mole"),
            new Quote("fuel_is_life", 4, "hangar/write_off"),
            new Quote("fuel_is_life", 5, "hangar/tug"),
            new Quote("company_property", 1, "restore/prospector"));

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        List<String> problems = context.computeOnClient(client -> {
            List<String> found = new ArrayList<>();
            for (Quote quote : QUOTES) {
                String page = HandbookScreen.chapterText(
                                Identifier.fromNamespaceAndPath("deepcharter", quote.chapter()), quote.part())
                        .getString();
                String price = "$" + Money.format(Entries.of(quote.entry()).dollars());
                if (!page.contains(price)) {
                    found.add(quote + " does not say " + price + ": " + page);
                }
            }
            return found;
        });
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("\n", problems));
        }
    }
}
