package io.github.pkeppeler.deepcharter.client.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;

/**
 * A small file of this client's settings under {@code config/}, one JSON object with a {@code version}. A file of
 * another version, or one that cannot be read, is never written over (a newer build may own it), so that run's choices
 * live in memory only.
 */
public final class SettingsFile {
    private static final int VERSION = 1;

    private final Path file;
    private boolean writable = true;

    public SettingsFile(Path file) {
        this.file = file;
    }

    /** False once the file has turned out to be another build's, or damaged. */
    public boolean isWritable() {
        return writable;
    }

    /**
     * Hands {@code reader} what the file holds, if it is there. Answers false when it cannot be read, or {@code reader}
     * could not make it out: then what that has taken in so far is not to be used.
     */
    public boolean read(Consumer<JsonObject> reader) {
        if (!Files.exists(file)) {
            return true;
        }
        try (Reader text = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(text).getAsJsonObject();
            if (!root.has("version") || root.get("version").getAsInt() != VERSION) {
                writable = false;
                DeepCharter.LOGGER.warn("The settings file {} has another version; they stay in memory", file);
                return false;
            }
            reader.accept(root);
            return true;
        } catch (IOException
                | JsonParseException
                | IllegalStateException
                | IllegalArgumentException
                | UnsupportedOperationException
                | ClassCastException
                | NullPointerException e) {
            writable = false;
            DeepCharter.LOGGER.warn("The settings file {} cannot be read; they stay in memory", file, e);
            return false;
        }
    }

    /** Writes {@code settings}, to which the version is added, in place of what the file held. */
    public void write(JsonObject settings) {
        if (!writable) {
            return;
        }
        settings.addProperty("version", VERSION);
        try {
            Files.createDirectories(file.getParent());
            // Written beside and moved over, so a crash never leaves half a file.
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, settings.toString(), StandardCharsets.UTF_8);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            DeepCharter.LOGGER.warn("Cannot write the settings to {}; they stay in memory", file, e);
        }
    }
}
