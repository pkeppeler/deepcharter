package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.market.OrePriceTooltip;
import io.github.pkeppeler.deepcharter.ore.LoadTooltip;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreLoad;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreTuning;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

/**
 * Client GameTest for #853: carried ore reaches the client as an Overburdened status with its own icon and name, and an
 * ore stack's tooltip says it is heavy, in the language file's words. #1952: a load too light to feel shows no status,
 * and a light one that shows says how light.
 */
public class OverburdenedClientTest implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 10;
    private static final Identifier ICON =
            Identifier.fromNamespaceAndPath("deepcharter", "textures/mob_effect/overburdened.png");

    private static final int GUI_WIDTH = 427;
    private static final int INVENTORY_WIDTH = 176;
    private static final int EFFECT_SPACING = 7;
    private static final int EFFECT_TEXT_OFFSET = 32;
    /** Below this much room the inventory draws the compact, icon-only effect list. */
    private static final int EFFECT_PANEL_MIN = 120 - EFFECT_SPACING;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the player and level", client -> client.player != null && client.level != null);
            aLightLoadReadsAsLight(context, singleplayer);
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .setItem(0, OreRegistry.stack(OreType.EINSTEINIUM)));
            ClientWait.until(context, "the Overburdened status for the Einsteinium on the client", client -> {
                MobEffectInstance effect = ClientSession.player(client).getEffect(OreRegistry.OVERBURDENED);
                return effect != null && effect.getAmplifier() == 3;
            });

            MobEffectInstance shown = context.computeOnClient(
                    client -> ClientSession.player(client).getEffect(OreRegistry.OVERBURDENED));
            require(
                    shown != null && shown.getAmplifier() == 3,
                    "Einsteinium should show level IV (amplifier 3), got " + shown);
            require(
                    context.computeOnClient(client -> OreRegistry.OVERBURDENED
                                    .value()
                                    .getDisplayName()
                                    .getString())
                            .equals("Ore/Fuel"),
                    "the status should be called Ore/Fuel, which names both causes (#1280) and fits the inventory list");
            require(
                    context.computeOnClient(client -> Hud.getMobEffectSprite(OreRegistry.OVERBURDENED))
                            .equals(Identifier.fromNamespaceAndPath("deepcharter", "mob_effect/overburdened")),
                    "the HUD and the inventory should draw the status from its own sprite");
            require(
                    context.computeOnClient(client ->
                            client.getResourceManager().getResource(ICON).isPresent()),
                    "the icon texture " + ICON + " should ship in the mod");

            // The inventory clips an effect's name to the panel's width less the icon column and a margin
            // (EffectsInInventory): at the default
            // 427 x 240 GUI the panel starts 2 px right of the inventory, which is 176 wide and centred.
            int panel = GUI_WIDTH - ((GUI_WIDTH - INVENTORY_WIDTH) / 2 + INVENTORY_WIDTH + 2) - EFFECT_SPACING;
            int clip = panel - EFFECT_TEXT_OFFSET - EFFECT_SPACING;
            int capLevel = (int) Math.round(OreTuning.DEFAULT.maxSlowdown()
                    / (OreTuning.DEFAULT.slowdownPerMass() * OreTuning.DEFAULT.massScale()));
            int widest = context.computeOnClient(client -> client.font.width(Component.empty()
                    .append(OreRegistry.OVERBURDENED.value().getDisplayName())
                    .append(" ")
                    .append(Component.translatable("enchantment.level." + capLevel))));
            require(
                    panel >= EFFECT_PANEL_MIN && widest <= clip,
                    "the status at its cap level (" + capLevel + ") is " + widest
                            + " px wide and the inventory clips an effect name at " + clip
                            + " px, so the level would be cut off");

            ItemStack ore = OreRegistry.stack(OreType.EINSTEINIUM);
            List<String> lines = context.computeOnClient(client ->
                    ore
                            .getTooltipLines(Item.TooltipContext.of(client.level), client.player, TooltipFlag.NORMAL)
                            .stream()
                            .map(Component::getString)
                            .toList());
            require(
                    lines.equals(List.of(
                            ore.getHoverName().getString(),
                            "Mass 20",
                            "Sells for $2,000 at the colony, $1,600 at an outpost",
                            "Heavy: a load of it slows you.",
                            "Won't stack. Haul it in your pod's cargo bay.")),
                    "an ore tooltip should give its mass, its price, say it is heavy and where to haul it, listed "
                            + lines);
            // The can's heavy line is added by a client hook, so only a client sees it (#2372).
            ItemStack can = new ItemStack(FuelRegistry.FUEL_CAN);
            List<String> canLines = context.computeOnClient(client ->
                    can
                            .getTooltipLines(Item.TooltipContext.of(client.level), client.player, TooltipFlag.NORMAL)
                            .stream()
                            .map(Component::getString)
                            .toList());
            require(
                    canLines.contains(
                            Component.translatable("deepcharter.fuel.can.heavy").getString()),
                    "a fuel can's tooltip should say it is heavy, listed " + canLines);
            // #1669: every ore's price sits beside its mass, on the tooltip the player sees.
            for (OreType type : OreType.values()) {
                ItemStack each = OreRegistry.stack(type);
                List<String> tooltip =
                        context.computeOnClient(client -> each
                                .getTooltipLines(
                                        Item.TooltipContext.of(client.level), client.player, TooltipFlag.NORMAL)
                                .stream()
                                .map(Component::getString)
                                .toList());
                String price = OrePriceTooltip.line(each).orElseThrow().getString();
                require(
                        tooltip.size() > 2
                                && tooltip.get(1).startsWith("Mass ")
                                && tooltip.get(2).equals(price),
                        type + "'s tooltip should give its price under its mass, listed " + tooltip);
            }
        }
    }

    /**
     * #1952: one coal is too light to feel, so it reaches the client as a load with no status; five coal show the
     * status at level I, and its tooltip says how little that is.
     */
    private static void aLightLoadReadsAsLight(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        float coal = FuelTuning.DEFAULT.weight().coal();
        int oneCoal = OreEncumbrance.tenths(coal);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .setItem(0, new ItemStack(Items.COAL)));
        ClientWait.until(
                context,
                "one coal's load on the client",
                client -> loadOf(client).packTenths() == oneCoal);
        context.waitTicks(SETTLE_TICKS);
        require(
                !context.computeOnClient(client -> ClientSession.player(client).hasEffect(OreRegistry.OVERBURDENED)),
                "one coal (" + coal + ") slows by less than anyone feels, so it shows no status");

        int few = 5;
        float mass = few * coal;
        require(OreTuning.DEFAULT.slowdown(mass) > 0, few + " coal should be a load a player feels");
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .setItem(0, new ItemStack(Items.COAL, few)));
        ClientWait.until(
                context,
                "the status for " + few + " coal",
                client -> ClientSession.player(client).hasEffect(OreRegistry.OVERBURDENED)
                        && loadOf(client).packTenths() == OreEncumbrance.tenths(mass));
        List<String> lines = context.computeOnClient(client -> {
            MobEffectInstance effect = Objects.requireNonNull(
                    ClientSession.player(client).getEffect(OreRegistry.OVERBURDENED), "the status is shown");
            return LoadTooltip.lines(effect, effect.getEffect().value().getDisplayName(), ClientSession.player(client))
                    .orElseThrow()
                    .stream()
                    .map(Component::getString)
                    .toList();
        });
        String percent = Long.toString(Math.round(OreTuning.DEFAULT.slowdown(mass) * 100));
        require(
                lines.equals(List.of(
                        "Ore/Fuel",
                        "Mass " + OreEncumbrance.shown(OreEncumbrance.tenths(mass)) + ", walking " + percent
                                + "% slower",
                        Component.translatable("effect.deepcharter.overburdened.counts")
                                .getString(),
                        "Stow it in your pod to walk freely")),
                "a light load's tooltip gives its small mass and slowdown, listed " + lines);
    }

    private static OreLoad loadOf(Minecraft client) {
        return Versioned.readable(ClientSession.player(client), OreRegistry.ORE_LOAD)
                .orElse(OreLoad.NONE);
    }
}
