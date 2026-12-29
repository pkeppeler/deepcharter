package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Registers the handbook item, the Note block, the {@code deepcharter:directive} criterion, the read-marks attachment, the chapters and the sync. */
public final class HandbookRegistry {
    public static final Identifier HANDBOOK_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook");

    public static final Item HANDBOOK = registerHandbook();

    public static final Identifier NOTE_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "note");

    /** A Note lying in the world, with its item. Unbreakable in survival: it is a find, not a resource. */
    public static final Block NOTE = registerNote();

    public static final DirectiveTrigger DIRECTIVE_TRIGGER = Registry.register(
            BuiltInRegistries.TRIGGER_TYPES,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "directive"),
            new DirectiveTrigger());

    /** What one player has read: persistent, kept on death, sent to the player alone. */
    public static final AttachmentType<Versioned<ReadMarks>> READ_MARKS = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "read_marks"),
            builder -> builder.persistent(ReadMarks.CODEC)
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(ReadMarks.DEFAULT))
                    .syncWith(
                            Versioned.streamCodec(ReadMarks.VERSION, ReadMarks.STREAM),
                            AttachmentSyncPredicate.targetOnly()));

    /** What the objective line keeps about one player: persistent, kept on death. */
    public static final AttachmentType<Versioned<ObjectiveMemory>> OBJECTIVE_MEMORY = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "objective_memory"),
            builder -> builder.persistent(ObjectiveMemory.CODEC)
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(ObjectiveMemory.DEFAULT)));

    private HandbookRegistry() {}

    public static void register() {
        HandbookChapters.register();
        ServerLifecycleEvents.SERVER_STARTED.register(HandbookChapters::validate);
        HandbookProgress.register();
        ObjectiveLines.register();
        HandbookReadPayload.register();
        HandbookParts.register();
        Notes.register();
        OpenNotePayload.register();
        HandbookItems.register();
    }

    private static Block registerNote() {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, NOTE_ID);
        Block block = Registry.register(
                BuiltInRegistries.BLOCK,
                blockKey,
                new NoteBlock(BlockBehaviour.Properties.of()
                        .setId(blockKey)
                        .strength(-1.0F, Blocks.BEDROCK.getExplosionResistance())
                        .sound(SoundType.WOOL)
                        .noOcclusion()
                        .noLootTable()));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, NOTE_ID);
        Registry.register(
                BuiltInRegistries.ITEM,
                itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        return block;
    }

    private static Item registerHandbook() {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, HANDBOOK_ID);
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                new HandbookItem(new Item.Properties().setId(key).stacksTo(1)));
    }
}
