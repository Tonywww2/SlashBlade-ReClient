package com.tonywww.reclient_testbed;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * One JSON object per line. {@code t} is {@link System#nanoTime()} in milliseconds, which is the same clock for every
 * process on one machine, so the client, server and proxy logs can be merged directly.
 */
public final class JsonLog {
    private final BufferedWriter out;
    private int pending;

    public JsonLog(Path file) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            this.out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot open testbed log " + file, e);
        }
    }

    /** The log of the n-th world: the first one has the plain name. */
    public static Path numbered(Path file, int n) {
        return n == 0 ? file : file.resolveSibling((n + 1) + "-" + file.getFileName());
    }

    public static double now() {
        return System.nanoTime() / 1.0e6;
    }

    /** {@code kv} alternates key and value; numbers and booleans are written raw, everything else as a string. */
    public void log(String event, Object... kv) {
        StringBuilder sb = new StringBuilder(96);
        sb.append("{\"e\":\"").append(event).append("\",\"t\":").append(String.format(Locale.ROOT, "%.3f", now()));
        for (int i = 0; i + 1 < kv.length; i += 2) {
            sb.append(",\"").append(kv[i]).append("\":");
            Object v = kv[i + 1];
            if (v == null) {
                sb.append("null");
            } else if (v instanceof Double || v instanceof Float) {
                sb.append(String.format(Locale.ROOT, "%.3f", ((Number) v).doubleValue()));
            } else if (v instanceof Number || v instanceof Boolean) {
                sb.append(v);
            } else {
                sb.append('"').append(v.toString().replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
            }
        }
        sb.append("}\n");
        synchronized (this.out) {
            try {
                this.out.write(sb.toString());
                if (++this.pending >= 64) {
                    this.pending = 0;
                    this.out.flush();
                }
            } catch (IOException ignored) {
                // The log is best effort; a full disk must not crash the game under test.
            }
        }
    }

    public void flush() {
        synchronized (this.out) {
            try {
                this.out.flush();
            } catch (IOException ignored) {
            }
        }
    }
}
