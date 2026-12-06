package io.github.pkeppeler.deepcharter.test.support;

import java.util.Arrays;

/** Reads an OGG Vorbis file's identification header. */
public final class OggHeader {
    private OggHeader() {}

    /** The channel count in the identification header in {@code head}, a file's first bytes, or -1 if none. */
    public static int channels(byte[] head) {
        byte[] magic = {1, 'v', 'o', 'r', 'b', 'i', 's'};
        for (int i = 0; i + magic.length + 5 <= head.length; i++) {
            if (Arrays.equals(head, i, i + magic.length, magic, 0, magic.length)) {
                // The packet type and "vorbis" (7 bytes), the version (4), then the channel count (1).
                return head[i + magic.length + 4] & 0xff;
            }
        }
        return -1;
    }
}
