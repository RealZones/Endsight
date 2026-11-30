package com.endsight.storage;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Compresses and writes NBT files off the client thread.
 *
 * The periodic storage and recipe saves used to gzip and write on the tick, every 15 s,
 * whatever screen was open. With many pages that is a visible hitch, and it landed in the
 * middle of menu animations, which is what read as the click GUI "freezing". The stacks are
 * still encoded on the client thread (codecs touch registries and live item data); only the
 * finished tag crosses over, and nothing else holds it, so there is no shared state.
 * One thread keeps writes to the same file in order.
 */
final class BackgroundNbt {
    private BackgroundNbt() {}

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Endsight NBT writer");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    static void write(CompoundTag root, Path path, String what) {
        IO.execute(() -> writeNow(root, path, what));
    }

    /** On shutdown: wait for queued writes, then write this one on the caller. */
    static void writeAndWait(CompoundTag root, Path path, String what) {
        flush();
        writeNow(root, path, what);
    }

    static void flush() {
        try {
            IO.submit(() -> {}).get(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // A stuck disk at shutdown should not hang the game closing.
        }
    }

    private static void writeNow(CompoundTag root, Path path, String what) {
        try {
            Files.createDirectories(path.getParent());
            NbtIo.writeCompressed(root, path);
        } catch (IOException | RuntimeException e) {
            System.err.println("[Endsight] could not write " + what + ": " + e);
        }
    }
}
