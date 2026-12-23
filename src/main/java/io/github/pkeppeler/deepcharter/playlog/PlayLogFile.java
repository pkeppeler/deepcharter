package io.github.pkeppeler.deepcharter.playlog;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * The file of the play log: appends one line at a time. A line is a few hundred bytes and there are a few a minute, so
 * it is written where the event happens and no queue can lose it. At the size limit the file is moved over the one
 * older file and a new one begins. A write that fails (a full disk, a directory in the way) is logged once and the line
 * is dropped: nothing here throws.
 */
public final class PlayLogFile {
    private final Path path;
    private final long maxBytes;
    private boolean failed;

    public PlayLogFile(Path path, long maxBytes) {
        this.path = path;
        this.maxBytes = maxBytes;
    }

    /** The one older file: the log as it was when it last reached the limit. */
    public static Path older(Path path) {
        return path.resolveSibling(path.getFileName() + ".1");
    }

    public void append(String line) {
        try {
            byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
            long size = Files.isRegularFile(path) ? Files.size(path) : 0;
            if (size > 0 && size + bytes.length > maxBytes) {
                Files.move(path, older(path), StandardCopyOption.REPLACE_EXISTING);
            } else if (size > 0 && !endsWithNewline(size)) {
                // A line cut short by a crash stays one bad line, and does not take this one with it.
                Files.writeString(path, "\n", StandardOpenOption.APPEND);
            }
            Files.write(path, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            if (!failed) {
                failed = true;
                DeepCharter.LOGGER.error("Play log: cannot write {}, lines are dropped until it can", path, e);
            }
            return;
        }
        failed = false;
    }

    private boolean endsWithNewline(long size) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            file.seek(size - 1);
            return file.read() == '\n';
        }
    }
}
