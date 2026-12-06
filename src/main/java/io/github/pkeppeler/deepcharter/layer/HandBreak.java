package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The one rule for what a hand breaks with depth (#1647, ADR 0131, which supersedes ADR 0069's brute force).
 *
 * <ul>
 *   <li>Pod-only blocks: the breach crust, the grained crust (#1022), Company rock ({@code deepcharter:undiggable})
 *       and the rock of layer 2 and below ({@code deepcharter:deep_rock}, which includes {@code #c:ores}). No vanilla
 *       tool breaks one, however good: it makes no progress, and the game says why.</li>
 *   <li>A drill ({@link HandDrill}) cuts natural rock in its reach at its flat speed, in layer 1 too, and is refused
 *       below it. No drill cuts the crusts or Company rock.</li>
 *   <li>Natural rock in layer 1 below its first zone breaks slower by hand with depth ({@link HandDepth}).</li>
 * </ul>
 *
 * <p>A pod drill or a charge removes blocks directly and never meets this. It reads only the level, so it runs on the
 * client as well: {@code BlockStateBaseMixin} gives both sides the same progress, so the client never predicts a break
 * the server refuses. Creative players are exempt from all of it.
 */
public final class HandBreak {
    /** Rock below layer 1 is pod-only for a vanilla tool; {@code #c:ores} is part of it. */
    private static final TagKey<Block> DEEP_ROCK =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "deep_rock"));

    /**
     * Blocks only a pod's drill frees, at any depth (#1959): buried scrap, which a pick would out-dig a pod for ten
     * times over in the Topsoil Claims. A charge shatters one and leaves nothing.
     */
    private static final TagKey<Block> POD_DRILL_ONLY =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_drill_only"));

    /** The line for the first swing at rock that slows a hand tool. */
    public static final String HARDENING_KEY = "deepcharter.layer.hand.hardening";
    /** The action bar line while a hand tool mines rock that slows it; its argument is the slowdown. */
    public static final String SLOWED_KEY = "deepcharter.layer.hand.slowed";

    /** Players the server has told each line, for this session and not saved: it forgets them on disconnect. */
    private static final Set<String> TOLD = ConcurrentHashMap.newKeySet();

    /** The slowdown each player's action bar last showed, so it is sent again only when it changes. */
    private static final Map<UUID, String> LAST_SLOWED = new ConcurrentHashMap<>();

    private HandBreak() {}

    public static void init() {
        // The client refuses a swing first (HandBreakClient), so no crack starts; this is the server's copy, and the
        // one that says the line for a slowed pick, which the client lets through.
        AttackBlockCallback.EVENT.register(HandBreak::onSwing);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            String prefix = handler.getPlayer().getUUID() + "/";
            TOLD.removeIf(told -> told.startsWith(prefix));
            LAST_SLOWED.remove(handler.getPlayer().getUUID());
        });
    }

    /**
     * True for a block no vanilla hand tool breaks: crust, Company rock, buried scrap, and deep rock below layer 1. It
     * reads only the level, so it works on the client.
     */
    public static boolean isPodOnly(Level level, BlockPos pos, BlockState state) {
        // Picking through a grained floor would skip the breach as surely as picking through breach crust.
        if (neverByHand(state)) {
            return true;
        }
        return state.is(DEEP_ROCK) && layerOf(level, pos) > 1;
    }

    /** The crusts, Company rock and buried scrap: no hand tool of any tier cuts them. */
    private static boolean neverByHand(BlockState state) {
        return state.is(LayerBlocks.BREACH_CRUST)
                || state.is(LayerBlocks.GRAINED_CRUST)
                || state.is(HazardBlocks.UNDIGGABLE)
                || state.is(POD_DRILL_ONLY);
    }

    /**
     * The layer a block counts as, which decides whether rock is pod-only (below layer 1) and how a drill fares. The
     * crust counts as the layer whose floor it is. Unbuilt depth of the campaign world counts as the layer below the
     * last one built; the surface and a level outside the chain (the Nether, the End, a dimension type given inline)
     * count as layer 1. It never throws.
     */
    public static int layerOf(Level level, BlockPos pos) {
        // A dimension type a data pack gives inline has no key, which LayerChain rejects: such a level is outside
        // the chain.
        if (outsideChain(level)) {
            return 1;
        }
        return LayerChain.layerAt(level, pos.getY())
                .map(Band::layer)
                .orElseGet(() -> unbuiltDepth(level, pos) ? CampaignBands.lastLayer() + 1 : 1);
    }

    /** True for a level whose dimension type is given inline: outside the chain, where LayerChain would throw. */
    static boolean outsideChain(Level level) {
        return !level.dimension().equals(Level.OVERWORLD)
                && !LayerChain.isCampaign(level)
                && level.dimensionTypeRegistration().unwrapKey().isEmpty();
    }

    /** The layer a drill reads at {@code pos}; empty on the surface and outside the chain, where it is a pick. */
    private static OptionalInt drillLayer(Level level, BlockPos pos) {
        if (outsideChain(level)) {
            return OptionalInt.empty();
        }
        Optional<Band> band = LayerChain.layerAt(level, pos.getY());
        if (band.isPresent()) {
            return OptionalInt.of(band.get().layer());
        }
        return unbuiltDepth(level, pos) ? OptionalInt.of(CampaignBands.lastLayer() + 1) : OptionalInt.empty();
    }

    private static boolean unbuiltDepth(Level level, BlockPos pos) {
        return LayerChain.isCampaign(level)
                && pos.getY() < CampaignBands.layer(CampaignBands.lastLayer()).minY();
    }

    /**
     * The destroy progress the rule sets for {@code player} on {@code state}, or empty to leave vanilla's: a drill's
     * flat speed on natural rock of a layer (none past its reach), none for a pod-only block, and a slowed pick on
     * layer 1 rock below its first zone.
     */
    public static Optional<Float> progress(Player player, Level level, BlockPos pos, BlockState state) {
        if (player.isCreative()) {
            return Optional.empty();
        }
        Optional<HandDrill> drill = HandDrill.of(player.getMainHandItem());
        if (drill.isPresent() && state.is(DEEP_ROCK) && !neverByHand(state)) {
            OptionalInt layer = drillLayer(level, pos);
            if (layer.isPresent()) {
                return Optional.of(
                        drill.get().reaches(layer.getAsInt())
                                ? 1.0F / drill.get().ticksIn(layer.getAsInt())
                                : 0.0F);
            }
        }
        if (isPodOnly(level, pos, state)) {
            return Optional.of(0.0F);
        }
        double slowdown = HandDepth.slowdown(level, pos, state);
        if (slowdown > 1.0) {
            return Optional.of((float) (HandDepth.baseProgress(player, level, pos, state) / slowdown));
        }
        return Optional.empty();
    }

    /** True when the rule stops {@code player} breaking {@code state} at all. */
    public static boolean refuses(Player player, Level level, BlockPos pos, BlockState state) {
        return progress(player, level, pos, state)
                .filter(progress -> progress == 0.0F)
                .isPresent();
    }

    /** Why {@code player} cannot break {@code state} at all, or empty when they can. */
    public static Optional<HandRefusal> refusal(Player player, Level level, BlockPos pos, BlockState state) {
        if (!refuses(player, level, pos, state)) {
            return Optional.empty();
        }
        if (state.is(POD_DRILL_ONLY)) {
            return Optional.of(HandRefusal.POD_DRILL_ONLY);
        }
        if (neverByHand(state)) {
            return Optional.of(HandRefusal.POD_ONLY);
        }
        if (HandDrill.of(player.getMainHandItem()).isPresent()) {
            int layer = layerOf(level, pos);
            boolean anyReaches = Arrays.stream(HandDrill.values()).anyMatch(drill -> drill.reaches(layer));
            return Optional.of(anyReaches ? HandRefusal.BEYOND_DRILL : HandRefusal.BEYOND_EVERY_DRILL);
        }
        // An item that makes no progress on ordinary rock (no speed at all) is no case of the rule: say nothing.
        return isPodOnly(level, pos, state) ? Optional.of(HandRefusal.TOO_HARD) : Optional.empty();
    }

    /**
     * True when {@code player} mines {@code state} slower than vanilla because of depth by enough to say so: a pick,
     * not a drill, at {@code shownFrom} times or more. A slowdown under it (the first rows below the Topsoil Claims)
     * still applies, and is too small to tell.
     */
    public static boolean slowed(Player player, Level level, BlockPos pos, BlockState state) {
        return !player.isCreative()
                && HandDrill.of(player.getMainHandItem()).isEmpty()
                && HandDepth.slowdown(level, pos, state)
                        >= LayerTuning.DEFAULT.handBreak().shownFrom();
    }

    /** How many times slower, as the player reads it: one decimal under 2 ("1.5"), whole from there ("37"). */
    public static String slowedFigure(double slowdown) {
        return slowdown < 2.0 ? String.format(Locale.ROOT, "%.1f", slowdown) : Long.toString(Math.round(slowdown));
    }

    /** The action bar line and readout hint for a pick slowed by {@code slowdown}. */
    public static Component slowedLine(double slowdown) {
        return Component.translatable(SLOWED_KEY, slowedFigure(slowdown));
    }

    /**
     * True when the action bar may echo {@code refusal} on a refused swing at {@code gameTime}. The echo is the
     * smallest of the cues and never takes the bar from anything else: not while the crosshair readout already says
     * the same reason, not while another line (a cave-in warning, a gas blast, a creature's grab) is still on the bar,
     * and at most once every {@code refusalEchoTicks} ({@code last}, or -1 for never). {@code liveLine} is the lang key
     * of the line on the bar now, empty when the bar is clear.
     */
    public static boolean echoDue(
            HandRefusal refusal, long last, long gameTime, boolean readoutSaysIt, Optional<String> liveLine) {
        if (readoutSaysIt) {
            return false;
        }
        if (liveLine.isPresent() && !liveLine.get().equals(refusal.hint())) {
            return false;
        }
        return last < 0 || gameTime - last >= LayerTuning.DEFAULT.handBreak().refusalEchoTicks();
    }

    /**
     * Says {@code key} to {@code player} once a session on whichever side runs it; the client keeps its own set
     * ({@code HandBreakClient}).
     */
    private static void tellOnce(ServerPlayer player, String key) {
        if (TOLD.add(player.getUUID() + "/" + key)) {
            player.sendSystemMessage(Component.translatable(key));
        }
    }

    private static InteractionResult onSwing(
            Player player, Level level, InteractionHand hand, BlockPos pos, Direction direction) {
        if (level.isClientSide() || !(player instanceof ServerPlayer server)) {
            return InteractionResult.PASS;
        }
        BlockState state = level.getBlockState(pos);
        Optional<HandRefusal> refusal = refusal(player, level, pos, state);
        if (refusal.isPresent()) {
            // The action bar echo is the client's (HandBreakClient): only it can see the readout and the bar.
            tellOnce(server, refusal.get().chat());
            return InteractionResult.FAIL;
        }
        if (slowed(player, level, pos, state)) {
            tellOnce(server, HARDENING_KEY);
            // Only when the figure changes, so a line that matters more (the suit's air) is not pushed off the bar.
            double slowdown = HandDepth.slowdown(level, pos, state);
            String figure = slowedFigure(slowdown);
            if (!figure.equals(LAST_SLOWED.put(server.getUUID(), figure))) {
                // action-bar: deepcharter.layer.hand.slowed
                server.sendOverlayMessage(slowedLine(slowdown));
            }
        }
        return InteractionResult.PASS;
    }
}
