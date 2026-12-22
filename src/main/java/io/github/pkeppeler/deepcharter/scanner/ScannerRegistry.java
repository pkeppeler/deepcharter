package io.github.pkeppeler.deepcharter.scanner;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

/**
 * Registers the scanner unit, the item that becomes a scanner part when fitted, and the survey slip and its marks
 * (#1653). ScanSlice is plain shared code and its ore tag is data.
 */
public final class ScannerRegistry {
    /**
     * The loose scanner: a deep crate gives one (#2195). Using it on the player's pod fits the part; see {@link
     * io.github.pkeppeler.deepcharter.upgrade.PartFitting}.
     */
    public static final Item SCANNER_UNIT = unit();

    /** A survey slip (#1653): read, it marks one undug find on its reader's scanner. */
    public static final Item SURVEY_SLIP = surveySlip();

    /** The finds one player's survey slips have marked: persistent, kept on death, sent to the player alone. */
    public static final AttachmentType<Versioned<SurveyMarks>> SURVEY_MARKS = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "survey_marks"),
            builder -> builder.persistent(SurveyMarks.CODEC)
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(SurveyMarks.DEFAULT))
                    .syncWith(
                            Versioned.streamCodec(SurveyMarks.VERSION, SurveyMarks.STREAM),
                            AttachmentSyncPredicate.targetOnly()));

    private ScannerRegistry() {}

    private static Item surveySlip() {
        ResourceKey<Item> key =
                ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "survey_slip"));
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                new SurveySlipItem(new Item.Properties().setId(key).stacksTo(16)));
    }

    /** Loads the class, which registers the item. */
    public static void register() {}

    private static Item unit() {
        ResourceKey<Item> key = ResourceKey.create(
                Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scanner_unit"));
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                new Item(new Item.Properties().setId(key).stacksTo(1)));
    }
}
