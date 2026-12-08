package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "wreck-site" for #1678: an ordinary Prospector wreck site, approached down a bore through its roof
 * as a pilot comes on it, then seen whole from the breach and from the bank, its crew's camp and its split hold, and
 * its locker opened, and a locker rolled to hold a part; then the site as a pilot meets it, lit by nothing but the
 * pod's lamps, and PROSPECTOR-0002's site in its own light. The tour has night vision, because the layers are dark by
 * design; the last two stills have none. The camera follows the site's own axes, so it works wherever the seed put the
 * site, and on main's smaller bay too (the stills a bay that small cannot hold show rock: that is the before).
 */
public class WreckSiteScenario extends EvidenceScenario {
    /** The spacing cell of the ordinary site, the one {@code LayerStructuresScenario} tours: not the Prospector's. */
    private static final int CELL = 3;

    private static final int SETTLE_TICKS = 80;
    private static final int TICKS_PER_FRAME = 3;

    /** The bore down to the site's roof: 3 x 3, over u -4 to -2, from {@link #BORE_TOP} rows above the floor. */
    private static final int BORE_TOP = 24;

    /** The bore's bottom row, inside the hollow under any roof the site can have (its lowest over the bore is 6). */
    private static final int BORE_BOTTOM = 5;

    private static final int DESCENT_FRAMES = 8;

    /** Blocks round the site's middle that the locker search covers. */
    private static final int LOCKER_REACH = 9;

    private static final int LOCKER_TICKS = 40;

    /** The crew's locker's table, rolled here to find a seed whose locker holds a part. */
    private static final ResourceKey<LootTable> WRECK_LOCKER = ResourceKey.create(
            Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "chests/wreck_locker"));

    @Override
    protected String name() {
        return "wreck-site";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                player.getAbilities().mayfly = true;
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.addEffect(new MobEffectInstance(
                        MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
            });
            // The Handbook in the hand, its name and the vignette would cover the view.
            EvidencePins.handsHidden = true;
            EvidencePins.itemNameHidden = true;
            EvidencePins.vignetteHidden = true;
            try {
                tour(context, singleplayer);
            } finally {
                EvidencePins.reset();
            }
        }
    }

    private void tour(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        StructureSite site = prepare(singleplayer);
        ResourceKey<Level> layer =
                singleplayer.getServer().computeOnServer(s -> TestLayers.dimension(s, StructureKind.WRECK.layer()));
        descend(context, singleplayer, layer, site);
        still(context, singleplayer, layer, at(site, -13, 6, 0), at(site, 0, 1, 0), "scar-from-the-breach");
        still(context, singleplayer, layer, at(site, 8, 4.5, 0), at(site, -12, 1, 0), "scar-from-the-bank");
        still(context, singleplayer, layer, at(site, 1, 3.2, -2.5), at(site, -3, 0.3, -6.2), "crew-camp");
        still(context, singleplayer, layer, at(site, -1, 2.5, 1.5), at(site, -5, 0.5, 5), "split-hold");
        still(context, singleplayer, layer, at(site, -3, 2.5, -3), at(site, 0, 1, 0), "pod-from-the-camp");
        BlockPos barrel = locker(context, singleplayer, layer, site);
        lockerWithAPart(context, singleplayer, barrel);
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().removeEffect(MobEffects.NIGHT_VISION));
        byPodLamps(context, singleplayer, layer, site);
        StructureSite famous = LayerStructuresScenario.prepare(singleplayer, StructureKind.WRECK);
        still(
                context,
                singleplayer,
                layer,
                at(famous, 1.5, 2.5, 7.5),
                at(famous, 3.5, 0.5, 3.5),
                "prospector-0002-in-its-light");
    }

    /**
     * The ordinary site of {@link #CELL}, its chunks generated, and a bore cut down through its roof over the furrow.
     */
    private static StructureSite prepare(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> {
            int number = StructureKind.WRECK.layer();
            ServerLevel level = TestLayers.level(server, number);
            LayerChain.Band band = TestLayers.band(level, number);
            BlockPos conduit = Colony.anchor(server, ColonyAnchor.CONDUIT)
                    .orElseThrow(() -> new AssertionError("the colony was not built when the world started"));
            StructureSite site = StructureSite.in(
                    level.getSeed(), StructureKind.WRECK, band.minY(), band.height(), CELL, CELL, conduit);
            if (LayerStructures.prospector(level).filter(site::equals).isPresent()) {
                throw new AssertionError("cell " + CELL + " is the Prospector's own site");
            }
            BoundingBox box = site.bounds();
            for (int chunkX = (box.minX() >> 4) - 1; chunkX <= (box.maxX() >> 4) + 1; chunkX++) {
                for (int chunkZ = (box.minZ() >> 4) - 1; chunkZ <= (box.maxZ() >> 4) + 1; chunkZ++) {
                    level.getChunk(chunkX, chunkZ, ChunkStatus.FULL);
                }
            }
            BlockPos a = BlockPos.containing(at(site, -4, BORE_BOTTOM, -1));
            BlockPos b = BlockPos.containing(at(site, -2, BORE_TOP, 1));
            RoomCarver.carve(level, a, b, Blocks.AIR.defaultBlockState());
            return site;
        });
    }

    /**
     * Down the bore and into the scar, looking ahead along the skid at the pod; a still as the camera clears the roof.
     */
    private void descend(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ResourceKey<Level> layer,
            StructureSite site) {
        for (int i = 0; i < DESCENT_FRAMES; i++) {
            double y = BORE_TOP - 1 - (BORE_TOP - 1 - 3.0) * i / (DESCENT_FRAMES - 1);
            LayerStructuresScenario.fly(singleplayer, layer, at(site, -3, y, 0), at(site, 3, 0.5, 0));
            context.waitTicks(i == 0 ? SETTLE_TICKS : TICKS_PER_FRAME * 4);
            frame(context);
        }
        ClientChecks.withHudHidden(context, () -> screenshot(context, "approach-from-the-bore"));
    }

    private void still(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ResourceKey<Level> layer,
            Vec3 at,
            Vec3 target,
            String shot) {
        LayerStructuresScenario.fly(singleplayer, layer, at, target);
        context.waitTicks(SETTLE_TICKS);
        ClientChecks.withHudHidden(context, () -> screenshot(context, shot));
        frame(context);
    }

    /**
     * The crew's locker, found in the site wherever the blueprint puts it, opened as a player opens it: it fills from
     * its table.
     */
    private BlockPos locker(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ResourceKey<Level> layer,
            StructureSite site) {
        BlockPos barrel = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, StructureKind.WRECK.layer());
            for (BlockPos pos : BlockPos.betweenClosed(
                    site.origin().offset(-LOCKER_REACH, 0, -LOCKER_REACH),
                    site.origin().offset(LOCKER_REACH, 0, LOCKER_REACH))) {
                if (level.getBlockState(pos).is(Blocks.BARREL)) {
                    return pos.immutable();
                }
            }
            throw new AssertionError("no locker within " + LOCKER_REACH + " blocks of " + site.origin());
        });
        Vec3 centre = Vec3.atCenterOf(barrel);
        LayerStructuresScenario.fly(singleplayer, layer, centre.add(1.5, 0.5, 1.5), centre);
        context.waitTicks(SETTLE_TICKS);
        open(context, singleplayer, barrel);
        screenshot(context, "locker-opened");
        frame(context);
        close(context, singleplayer);
        return barrel;
    }

    /**
     * The same locker emptied and set to a seed whose roll holds a part unit, opened again with the cursor on the part,
     * so the still shows the unit's tier in its name.
     */
    private void lockerWithAPart(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos barrel) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, StructureKind.WRECK.layer());
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(barrel))
                    .create(LootContextParamSets.CHEST);
            LootTable table = server.reloadableRegistries().getLootTable(WRECK_LOCKER);
            long seed = 1;
            while (table.getRandomItems(params, seed).stream()
                    .noneMatch(stack -> PartUnits.trackOf(stack).isPresent())) {
                seed++;
            }
            if (!(level.getBlockEntity(barrel) instanceof RandomizableContainerBlockEntity locker)) {
                throw new AssertionError("no locker at " + barrel.toShortString());
            }
            locker.clearContent();
            locker.setLootTable(WRECK_LOCKER, seed);
        });
        open(context, singleplayer, barrel);
        AbstractContainerScreen<?> screen = context.computeOnClient(client -> {
            if (client.gui.screen() instanceof AbstractContainerScreen<?> open) {
                return open;
            }
            throw new AssertionError("the locker did not open, the screen is " + client.gui.screen());
        });
        Slot part = context.computeOnClient(client -> screen.getMenu().slots.stream()
                .filter(slot -> !(slot.container instanceof Inventory))
                .filter(slot -> PartUnits.trackOf(slot.getItem()).isPresent())
                .findFirst()
                .orElseThrow(() -> new AssertionError("the rolled locker holds no part unit")));
        SlotClicks.hover(context, screen, part);
        context.waitTicks(LOCKER_TICKS);
        screenshot(context, "locker-with-a-part");
        frame(context);
        close(context, singleplayer);
    }

    private static void open(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos barrel) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, StructureKind.WRECK.layer());
            MenuProvider menu = Objects.requireNonNull(
                    level.getBlockState(barrel).getMenuProvider(level, barrel),
                    () -> "no menu at " + barrel.toShortString());
            server.getPlayerList().getPlayers().getFirst().openMenu(menu);
        });
        context.waitTicks(LOCKER_TICKS);
    }

    private static void close(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().closeContainer());
        context.waitTicks(TICKS_PER_FRAME);
    }

    /**
     * The site as a pilot meets it, with no night vision: a Mole with tier 2 lights stands beside the wreck facing the
     * camp, and its lamps are the only light on it. The pod goes again after the still.
     */
    private void byPodLamps(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ResourceKey<Level> layer,
            StructureSite site) {
        PodEntity pod = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = TestLayers.level(server, StructureKind.WRECK.layer());
            Charters.found(server, player.getUUID(), "Demo Charter");
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            PodEntity mole = TestEntities.create(PodRegistry.POD, level);
            Vec3 spot = at(site, 1, 0, -3.3);
            Vec3 ahead = at(site, 1, 0, -6).subtract(spot);
            mole.setPos(spot.x, Math.floor(spot.y), spot.z);
            // Facing the camp, so its headlamps fall on it.
            mole.setYRot(Aim.along(ahead).yaw());
            level.addFreshEntity(mole);
            PodComponents.register(mole, charter);
            PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.LIGHTS, 2, charter));
            return mole;
        });
        still(context, singleplayer, layer, at(site, 2.5, 3.2, -1.2), at(site, -1, 0.3, -6.5), "by-the-pods-lamps");
        singleplayer.getServer().runOnServer(server -> pod.discard());
    }
}
