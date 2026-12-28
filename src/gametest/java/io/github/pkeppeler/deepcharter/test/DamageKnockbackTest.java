package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * A hit from one of the mod's own damage types leaves a standing person where they are (#2693). The server never moves
 * a player itself: the client does, with the velocity the server sends it. So that velocity is what would move them,
 * and the position check only catches the server moving them itself.
 */
public class DamageKnockbackTest {
    private static final ResourceKey<DamageType> HUSH =
            ResourceKey.create(Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath("deepcharter", "hush"));
    private static final List<ResourceKey<DamageType>> OURS =
            List.of(SuitRegistry.EXPOSURE, HUSH, WreckRegistry.HULL_LOSS);
    /** Small, so the person lives: the game's hull loss kills, but knockback is decided by the type, not the amount. */
    private static final float DAMAGE = 1f;

    /** The people stand in rows of this many, {@link #APART} blocks apart, on a floor the size of the empty structure. */
    private static final int IN_A_ROW = 3;

    private static final double APART = 2.5;
    private static final int FLOOR = 8;
    private static final int SETTLE_TICKS = 5;
    private static final double EPSILON = 1.0E-6;

    private static boolean still(Vec3 velocity) {
        return Math.abs(velocity.x) < EPSILON && Math.abs(velocity.z) < EPSILON && velocity.y < EPSILON;
    }

    @GameTest
    public void aHitFromOurDamageTypesShovesNobody(GameTestHelper helper) {
        List<Identifier> unlisted = helper.getLevel()
                .registryAccess()
                .lookupOrThrow(Registries.DAMAGE_TYPE)
                .listElementIds()
                .filter(key -> key.identifier().getNamespace().equals("deepcharter") && !OURS.contains(key))
                .map(ResourceKey::identifier)
                .toList();
        expect(helper, unlisted.isEmpty(), "add to OURS the damage types this test does not hurt with: %s", unlisted);
        expect(helper, OURS.size() <= IN_A_ROW * IN_A_ROW, "no room on the floor for %d people", OURS.size());
        for (int x = 0; x < FLOOR; x++) {
            for (int z = 0; z < FLOOR; z++) {
                helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
        List<MockPlayer> mocks = new ArrayList<>();
        for (int i = 0; i < OURS.size(); i++) {
            MockPlayer mock = MockPlayers.join(helper, "knockback-" + i);
            mock.player().setGameMode(GameType.SURVIVAL);
            int column = i % IN_A_ROW;
            int row = i / IN_A_ROW;
            Vec3 stand = new Vec3(1.5 + APART * column, 1, 1.5 + APART * row);
            mock.teleportTo(helper.getLevel(), helper.absoluteVec(stand), 0f, 0f);
            mocks.add(mock);
        }
        List<Vec3> places = new ArrayList<>();
        List<Integer> sentBefore = new ArrayList<>();
        helper.startSequence()
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    ServerLevel level = helper.getLevel();
                    for (int i = 0; i < OURS.size(); i++) {
                        ServerPlayer player = mocks.get(i).player();
                        DamageSource source = new DamageSource(level.registryAccess()
                                .lookupOrThrow(Registries.DAMAGE_TYPE)
                                .getOrThrow(OURS.get(i)));
                        // Standing: a shove of someone on the ground also throws them up.
                        player.setOnGround(true);
                        player.setDeltaMovement(Vec3.ZERO);
                        places.add(player.position());
                        sentBefore.add(mocks.get(i).sequence().size());
                        float health = player.getHealth();
                        expect(
                                helper,
                                player.hurtServer(level, source, DAMAGE) && player.getHealth() < health,
                                "%s should hurt",
                                OURS.get(i).identifier());
                        expect(
                                helper,
                                still(player.getDeltaMovement()),
                                "%s should not move the person, their velocity is %s",
                                OURS.get(i).identifier(),
                                player.getDeltaMovement());
                    }
                })
                .thenExecuteAfter(SETTLE_TICKS, () -> {
                    for (int i = 0; i < OURS.size(); i++) {
                        MockPlayer mock = mocks.get(i);
                        ServerPlayer player = mock.player();
                        List<Object> sent = mock.sequence();
                        List<Vec3> velocities = sent.subList(sentBefore.get(i), sent.size()).stream()
                                .filter(packet -> packet instanceof ClientboundSetEntityMotionPacket motion
                                        && motion.id() == player.getId())
                                .map(packet -> ((ClientboundSetEntityMotionPacket) packet).movement())
                                .toList();
                        expect(
                                helper,
                                !velocities.isEmpty() && velocities.stream().allMatch(DamageKnockbackTest::still),
                                "%s should send the client no shove, it sent %s",
                                OURS.get(i).identifier(),
                                velocities);
                        expect(
                                helper,
                                player.position().distanceTo(places.get(i)) < EPSILON,
                                "%s should leave the person at %s, they are at %s",
                                OURS.get(i).identifier(),
                                places.get(i),
                                player.position());
                    }
                })
                .thenSucceed();
    }
}
