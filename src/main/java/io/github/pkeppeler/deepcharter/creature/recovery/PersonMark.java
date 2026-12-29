package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.FootGrips;
import io.github.pkeppeler.deepcharter.creature.Tallies;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits.Refusal;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.suit.OnFoot;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * A person on foot, shackled where they stand (#930). It keeps them for seconds and never to their harm: it takes no
 * hold of one with less than half of their suit or air, and lets go of one who comes to that, or is hurt.
 */
final class PersonMark implements RecoveryMark {
    private static final Identifier SHACKLE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "recovery_shackle");
    private static final List<Holder<Attribute>> STILL = List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH);
    /** Blocks before the person's feet at which it sits, in their sight and in reach of their hand. */
    private static final double BEFORE_THEM = 0.8;

    private final ServerPlayer person;

    PersonMark(ServerPlayer person) {
        this.person = person;
    }

    @Override
    public Entity body() {
        return person;
    }

    @Override
    public RecoveryTuning.Siphon siphon() {
        return RecoveryTuning.DEFAULT.foot().siphon();
    }

    @Override
    public boolean isGone(ServerLevel level) {
        return person.isRemoved() || person.level() != level || !OnFoot.is(person);
    }

    @Override
    public Optional<Refusal> refusal(ServerLevel level) {
        if (isGone(level)) {
            return Optional.of(Refusal.NOBODY);
        }
        if (Hush.isHeld(person) || FootGrips.holder(person) != null || Tallies.holds(person)) {
            return Optional.of(Refusal.HELD);
        }
        if (charter().isEmpty()) {
            return Optional.of(Refusal.NO_CHARTER);
        }
        if (ores() == 0) {
            return Optional.of(Refusal.NO_ORE);
        }
        if (leastLeft() < RecoveryTuning.DEFAULT.foot().leastLeft()) {
            return Optional.of(Refusal.SHORT_OF_AIR);
        }
        return DrawSources.inTowerLight(level, person.position()) ? Optional.of(Refusal.LIGHT) : Optional.empty();
    }

    /** The share of the suit or of the breath that is left, whichever is less; a suit that cannot be read has none. */
    private float leastLeft() {
        float suit = Versioned.readable(person, SuitRegistry.SUIT)
                .flatMap(state -> Versioned.readable(person, SuitRegistry.TRACKS)
                        .map(tracks -> state.reserve() / tracks.capacity(SuitTuning.DEFAULT)))
                .orElse(0f);
        return Math.min(suit, (float) person.getAirSupply() / person.getMaxAirSupply());
    }

    @Override
    public boolean isStanding() {
        return person.onGround() && !person.isPassenger();
    }

    @Override
    public Optional<Ends> ends(ServerLevel level, Vec3 heldAt, int since) {
        return person.hurtTime > 0
                        || RecoveryUnits.isTakenOff(person, heldAt)
                        || refusal(level).isPresent()
                ? Optional.of(Ends.WITH_NOTHING)
                : Optional.empty();
    }

    @Override
    public void takeHold(Vec3 from) {
        STILL.forEach(kind -> {
            AttributeInstance attribute = person.getAttribute(kind);
            if (attribute != null) {
                attribute.addOrUpdateTransientModifier(
                        new AttributeModifier(SHACKLE, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        });
    }

    @Override
    public void release() {
        STILL.forEach(kind -> {
            AttributeInstance attribute = person.getAttribute(kind);
            if (attribute != null) {
                attribute.removeModifier(SHACKLE);
            }
        });
    }

    @Override
    public Vec3 seat() {
        return person.position()
                .add(Vec3.directionFromRotation(0, person.getYRot()).scale(BEFORE_THEM));
    }

    @Override
    public boolean isMinded() {
        return true;
    }

    @Override
    public boolean cuts() {
        return false;
    }

    /** The loose ores of the pack. What is in a box or a bundle it leaves alone. */
    @Override
    public int ores() {
        Inventory pack = person.getInventory();
        int ores = 0;
        for (int slot = 0; slot < pack.getContainerSize(); slot++) {
            ItemStack stack = pack.getItem(slot);
            ores += OreRegistry.typeOf(stack).isPresent() ? stack.getCount() : 0;
        }
        return ores;
    }

    @Override
    public Optional<ItemStack> takeCheapest() {
        Inventory pack = person.getInventory();
        int found = -1;
        int least = Integer.MAX_VALUE;
        for (int slot = 0; slot < pack.getContainerSize(); slot++) {
            Optional<OreType> ore = OreRegistry.typeOf(pack.getItem(slot));
            if (ore.isPresent() && ore.get().value() < least) {
                least = ore.get().value();
                found = slot;
            }
        }
        if (found < 0) {
            return Optional.empty();
        }
        ItemStack ore = pack.getItem(found).split(1);
        changed();
        return Optional.of(ore);
    }

    private void changed() {
        person.getInventory().setChanged();
        person.containerMenu.broadcastChanges();
    }

    @Override
    public boolean giveBack(ServerLevel level, ItemStack ore) {
        if (person.isRemoved() || person.level() != level || !person.isAlive()) {
            return false;
        }
        boolean back = person.getInventory().add(ore);
        changed();
        return back;
    }

    @Override
    public Optional<CharterId> charter() {
        return Charters.readableCharterOf(person.level().getServer(), person.getUUID())
                .map(Charter::id);
    }

    @Override
    public List<ServerPlayer> people() {
        return List.of(person);
    }

    @Override
    public void tellHeld() {
        // action-bar: creature.deepcharter.recovery_shackled
        person.sendOverlayMessage(Component.translatable(
                "creature.deepcharter.recovery_shackled",
                RecoveryTuning.DEFAULT.clamp().blows()));
    }

    @Override
    public Component off() {
        // action-bar: creature.deepcharter.recovery_foot_off
        return Component.translatable("creature.deepcharter.recovery_foot_off");
    }

    @Override
    public void show(int hose, int siphoned, int cut) {}

    @Override
    public void tellTaken(int hose, int blows) {
        // action-bar: creature.deepcharter.recovery_foot_ore
        person.sendOverlayMessage(Component.translatable("creature.deepcharter.recovery_foot_ore", hose, blows));
    }
}
