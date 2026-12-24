package io.github.pkeppeler.deepcharter.waypoint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringUtil;

/**
 * A place a player marked (#2289).
 *
 * @param id tells it from the player's others, and is never given to another of theirs
 * @param name the player's own words, as {@link #clean} leaves them
 * @param mark its icon
 * @param spot where it is
 * @param shown false while the player has hidden it: it stays in their list
 */
public record Waypoint(int id, String name, WaypointMark mark, Spot spot, boolean shown) {
    /** The longest name, in characters. */
    public static final int MAX_NAME = 24;

    static final Codec<Waypoint> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.INT.fieldOf("id").forGetter(Waypoint::id),
                    Codec.STRING
                            .fieldOf("name")
                            .xmap(Waypoint::clean, name -> name)
                            .forGetter(Waypoint::name),
                    WaypointMark.CODEC.fieldOf("mark").forGetter(Waypoint::mark),
                    Spot.CODEC.fieldOf("spot").forGetter(Waypoint::spot),
                    Codec.BOOL.fieldOf("shown").forGetter(Waypoint::shown))
            .apply(instance, Waypoint::new));

    static final StreamCodec<ByteBuf, String> NAME_STREAM = ByteBufCodecs.stringUtf8(MAX_NAME);

    static final StreamCodec<ByteBuf, Waypoint> STREAM = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            Waypoint::id,
            NAME_STREAM,
            Waypoint::name,
            WaypointMark.STREAM,
            Waypoint::mark,
            Spot.STREAM,
            Waypoint::spot,
            ByteBufCodecs.BOOL,
            Waypoint::shown,
            Waypoint::new);

    /**
     * A place as any layer can read it, as the wreck's marker has it (ADR 0225).
     *
     * @param x the block east
     * @param depth how far below sea level, which counts across every layer
     * @param z the block south
     */
    public record Spot(int x, int depth, int z) {
        static final Codec<Spot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.INT.fieldOf("x").forGetter(Spot::x),
                        Codec.INT.fieldOf("depth").forGetter(Spot::depth),
                        Codec.INT.fieldOf("z").forGetter(Spot::z))
                .apply(instance, Spot::new));

        static final StreamCodec<ByteBuf, Spot> STREAM = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Spot::x,
                ByteBufCodecs.VAR_INT,
                Spot::depth,
                ByteBufCodecs.VAR_INT,
                Spot::z,
                Spot::new);
    }

    /** {@code name} with no formatting codes or control characters, no space round it, and cut to the longest. */
    public static String clean(String name) {
        String plain = StringUtil.filterText(name).strip();
        if (plain.length() <= MAX_NAME) {
            return plain;
        }
        // Never half of a character that takes two.
        int end = Character.isHighSurrogate(plain.charAt(MAX_NAME - 1)) ? MAX_NAME - 1 : MAX_NAME;
        return plain.substring(0, end).strip();
    }

    Waypoint changedTo(String newName, WaypointMark newMark) {
        return new Waypoint(id, newName, newMark, spot, shown);
    }

    /** Whether this and {@code other} are the same mark under the same name at the same place. */
    public boolean isLike(Waypoint other) {
        return name.equals(other.name) && mark == other.mark && spot.equals(other.spot);
    }

    /** This under another id: that of a player's own copy, or its number among a charter's. */
    Waypoint numbered(int number) {
        return new Waypoint(number, name, mark, spot, shown);
    }

    Waypoint shown(boolean show) {
        return new Waypoint(id, name, mark, spot, show);
    }
}
