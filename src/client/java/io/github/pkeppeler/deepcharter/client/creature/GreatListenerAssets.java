package io.github.pkeppeler.deepcharter.client.creature;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The ids of the Great Listener's look (#929), a skin a resource pack replaces file by file ({@code
 * docs/design/skins.md}). {@code tools/great_listener_body.py} writes the files. It has no animation file: what moves
 * it is the fight ({@link GreatListenerRig}).
 */
public final class GreatListenerAssets {
    /** The id GeckoLib knows the model ({@code geckolib/models/<RESOURCE>.geo.json}) by. */
    public static final String RESOURCE = "creature/great_listener";

    private static final String TEXTURE = "entity/great_listener";
    /** The threads of its nerve, drawn at full bright while it is awake and nothing holds it. */
    private static final String NERVE = "entity/great_listener_glowmask";
    /** Its nodes, lit or with a charge on them. */
    private static final String NODES = "entity/great_listener_nodes_glowmask";

    private GreatListenerAssets() {}

    public static Identifier resource() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, RESOURCE);
    }

    public static Identifier modelFile() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "geckolib/models/" + RESOURCE + ".geo.json");
    }

    public static Identifier texture() {
        return png(TEXTURE);
    }

    public static Identifier nerve() {
        return png(NERVE);
    }

    public static Identifier nodes() {
        return png(NODES);
    }

    private static Identifier png(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "textures/" + path + ".png");
    }

    /** Throws, naming the file, when one is missing: that would otherwise draw a missing-model cube in the roof. */
    static void check(ResourceManager resources) {
        for (Identifier file : new Identifier[] {modelFile(), texture(), nerve(), nodes()}) {
            if (resources.getResource(file).isEmpty()) {
                throw new IllegalStateException("The Great Listener has no file " + file);
            }
        }
    }
}
