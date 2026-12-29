package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.creature.boss.BossBlows;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** What the bosses share (#929): the form in which a fight is saved, and how its blows are counted to the last. */
public class BossRecordsTest {
    /** As a world wrote it before the record was shared. */
    private static final String SAVED = """
            {version: 1,
             charters: [{charter: [I; 1, 2, 3, 4], driven: 0.5f, heard: 1b}],
             awake: [{dimension: "minecraft:overworld", pos: [I; 10, -900, 20]}]}""";

    @GameTest
    public void aFightSavedBeforeIsReadAndWrittenAsItWas(GameTestHelper helper) throws CommandSyntaxException {
        Tag saved = TagParser.parseCompoundFully(SAVED);
        UndertowData data = UndertowData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        GlobalPos lair = GlobalPos.of(Level.OVERWORLD, new BlockPos(10, -900, 20));
        expect(helper, data.isAwakeAt(lair), "the lair at %s is awake", lair);
        Tag written = UndertowData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        expect(helper, written.equals(saved), "it is written as it was read: %s", written);
        // The record itself, which only the bosses read: driven and heard are what they were.
        String half = "driven:0.5f,heard:1b";
        expect(helper, written.toString().replace(" ", "").contains(half), "half driven and heard: %s", written);
        helper.succeed();
    }

    /** One of a charter and one of none fight side by side: each has a count, and it ends for both at once. */
    @GameTest
    public void aSignedAndAStrayPlayerCountTheSameBlows(GameTestHelper helper) {
        ServerPlayer signed = MockPlayers.join(helper, "BlowSigned").player();
        ServerPlayer stray = MockPlayers.join(helper, "BlowStray").player();
        TestCharters.found(helper, helper.getLevel().getServer(), signed);
        // Twelve shares of a twelfth come to a hair under one: without the snap the twelfth would not end it.
        for (int whole : new int[] {6, 12}) {
            strikeToTheEnd(helper, List.of(signed, stray), whole);
        }
        helper.succeed();
    }

    /** One who comes late has blows left when the first is done: the fight goes on, and the first is told theirs. */
    @GameTest
    public void whoIsDoneFightsOnForTheOther(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer signed = MockPlayers.join(helper, "BlowFirst").player();
        ServerPlayer stray = MockPlayers.join(helper, "BlowLate").player();
        TestCharters.found(helper, server, signed);
        UndertowData data = new UndertowData();
        BossBlows blows = new BossBlows(any -> data);
        for (int blow = 0; blow < 4; blow++) {
            blows.strike(server, List.of(signed), 6);
        }
        expect(
                helper,
                blows.driven(server, stray) == 0,
                "the stray has struck nothing: %s",
                blows.driven(server, stray));
        BossBlows.Struck struck = blows.strike(server, List.of(signed, stray), 6);
        expect(
                helper,
                struck.leftFor(server, signed) == 1,
                "one left for the first: %s",
                struck.leftFor(server, signed));
        struck = blows.strike(server, List.of(signed, stray), 6);
        expect(helper, blows.driven(server, signed) == 1, "the first is done: %s", blows.driven(server, signed));
        expect(helper, !struck.over(), "it goes on for the stray");
        for (ServerPlayer player : List.of(signed, stray)) {
            expect(helper, struck.leftFor(server, player) == 4, "four left: %s", struck.leftFor(server, player));
        }
        helper.succeed();
    }

    private static void strikeToTheEnd(GameTestHelper helper, List<ServerPlayer> crew, int whole) {
        MinecraftServer server = helper.getLevel().getServer();
        UndertowData data = new UndertowData();
        BossBlows blows = new BossBlows(any -> data);
        for (int blow = 1; blow <= whole; blow++) {
            BossBlows.Struck struck = blows.strike(server, crew, whole);
            expect(helper, struck.over() == (blow == whole), "blow %s of %s: over %s", blow, whole, struck.over());
            for (ServerPlayer player : crew) {
                int left = struck.leftFor(server, player);
                expect(helper, left == whole - blow, "blow %s of %s leaves %s", blow, whole, left);
            }
        }
        for (ServerPlayer player : crew) {
            expect(helper, blows.driven(server, player) == 1, "all of it: %s", blows.driven(server, player));
        }
    }
}
