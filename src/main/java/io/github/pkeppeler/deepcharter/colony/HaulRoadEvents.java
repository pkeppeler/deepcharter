package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * What the Haul Road does for a player who has signed on (#2200): its lamps light one by one ahead of them toward
 * town, and the first time they reach the old shaft the vein under it is whole again, so a late joiner does not find
 * it mined out. A lamp that is lit stays lit, which the block itself remembers.
 */
final class HaulRoadEvents {
    /** Feet this little under the road's level are on it. */
    private static final double SURFACE_SLACK = 0.1;

    /** A sound carries 16 blocks a unit of volume, so this one reaches the player a lamp lights for. */
    private static final float LAMP_VOLUME = 2.5F;

    private HaulRoadEvents() {}

    static void init() {
        HaulShare.init();
        ServerTickEvents.END_SERVER_TICK.register(HaulRoadEvents::tick);
        PayloadTypeRegistry.clientboundPlay().register(TownSightPayload.TYPE, TownSightPayload.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> showTown(server, handler.getPlayer()));
        TerminalEvents.POWERED.register(
                (server, by) -> server.getPlayerList().getPlayers().forEach(player -> showTown(server, player)));
    }

    /**
     * Shows the fuse in the toolbox only while the town has no power. Drawn from the saved power on a tick, as
     * {@link TownLights} draws the town, so a swap of the power that lasts no tick leaves the box as it was.
     */
    private static void drawToolbox(ServerLevel level, HaulRoad road) {
        TownPower power = TownPower.get(level.getServer());
        BlockPos at = road.hauler().pos();
        if (!power.isReadable() || !new LoadedBlocks(level).canChange(at)) {
            return;
        }
        BlockState state = level.getBlockState(at);
        if (state.is(ColonyKit.HAULER_LOCKER) && state.getValue(TextureProperties.ACTIVE) == power.powered()) {
            level.setBlock(at, state.setValue(TextureProperties.ACTIVE, !power.powered()), Block.UPDATE_CLIENTS);
        }
    }

    /** Tells the client where the town is, in a world with a Haul Road. */
    private static void showTown(MinecraftServer server, ServerPlayer player) {
        Optional<ColonySite.Placed> colony = Colony.placed(server);
        TownPower power = TownPower.get(server);
        if (colony.isPresent()
                && HaulRoad.of(server).isPresent()
                && ServerPlayNetworking.canSend(player, TownSightPayload.TYPE)) {
            boolean powered = power.isReadable() && power.powered();
            ServerPlayNetworking.send(player, new TownSightPayload(colony.get().center(), powered));
        }
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % HaulRoadTuning.DEFAULT.lampTicks() != 0 || !Charters.isReadable(server)) {
            return;
        }
        Optional<HaulRoad> road = HaulRoad.of(server);
        if (road.isEmpty()) {
            return;
        }
        ServerLevel level = server.overworld();
        drawToolbox(level, road.get());
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()
                    || !player.isAlive()
                    || Charters.readableCharterOf(server, player.getUUID()).isEmpty()) {
                continue;
            }
            lightAhead(level, road.get(), player);
            fillVein(level, road.get(), player);
        }
    }

    /** Lights the first dark lamp from just behind the player to a way ahead. Town is east, up the X axis. */
    private static void lightAhead(ServerLevel level, HaulRoad road, ServerPlayer player) {
        HaulRoadTuning tuning = HaulRoadTuning.DEFAULT;
        if (Math.abs(player.getZ() - road.roadHead().pos().getZ()) > tuning.lampsAside()) {
            return;
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (BlockPos lamp : road.lamps()) {
            double ahead = lamp.getX() - player.getX();
            if (ahead < -tuning.lampsBehind() || ahead > tuning.lampsAhead() || !blocks.canChange(lamp)) {
                continue;
            }
            BlockState state = level.getBlockState(lamp);
            if (state.is(ColonyBlocks.COMPANY_LAMP) && !state.getValue(TextureProperties.ACTIVE)) {
                level.setBlock(lamp, state.setValue(TextureProperties.ACTIVE, true), Block.UPDATE_CLIENTS);
                level.playSound(null, lamp, DeepSound.TOWN_LAMPS.event(), SoundSource.BLOCKS, LAMP_VOLUME, 1.0F);
                return;
            }
        }
    }

    /**
     * Makes the vein whole for a player at the shaft it has not been filled for. It waits while anyone, or any pod,
     * is below road level there, whose way out the ore could close. Only a fill that set ore counts against the
     * player, so a crew that arrives together each get one in turn.
     */
    private static void fillVein(ServerLevel level, HaulRoad road, ServerPlayer player) {
        HaulRoadData data = HaulRoadData.get(level.getServer());
        LoadedBlocks blocks = new LoadedBlocks(level);
        if (data.veined(player.getUUID())
                || !player.blockPosition().closerThan(road.shaft(), HaulRoadTuning.DEFAULT.veinReach())
                || !BlockPos.betweenClosedStream(road.veinBox()).allMatch(blocks::canChange)
                || anyoneBelow(level, road.shaft())) {
            return;
        }
        BlockState ore = OreRegistry.block(OreType.IRONIUM).defaultBlockState();
        boolean[] filled = {false};
        BlockPos.betweenClosedStream(road.veinBox()).forEach(pos -> {
            if (level.getBlockState(pos).isAir()) {
                level.setBlock(pos, ore, Block.UPDATE_ALL);
                filled[0] = true;
            }
        });
        if (filled[0]) {
            data.fillVeinFor(player.getUUID());
        }
    }

    /** Whether a player or a pod stands below the road's level anywhere round the shaft. */
    private static boolean anyoneBelow(ServerLevel level, BlockPos shaft) {
        double reach = HaulRoadTuning.DEFAULT.belowReach();
        AABB under = new AABB(
                shaft.getX() - reach,
                level.getMinY(),
                shaft.getZ() - reach,
                shaft.getX() + reach,
                shaft.getY() - SURFACE_SLACK,
                shaft.getZ() + reach);
        // entity-query: round the shaft, whose chunks a player is in; a pod farther off keeps its ticket with its pilot
        return !level.getEntitiesOfClass(
                        Entity.class,
                        under,
                        entity -> entity.getY() < shaft.getY() - SURFACE_SLACK
                                && (entity instanceof PodEntity
                                        || (entity instanceof Player other && !other.isSpectator())))
                .isEmpty();
    }
}
