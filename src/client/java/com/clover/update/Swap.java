package com.clover.update;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;

/**
 * Puts a downloaded jar in the old one's place once the game has closed, since Windows keeps the
 * jar of a running game locked. Runs on its own, without Minecraft, so it uses only plain Java.
 *
 * Fabric refuses to start with two Clover jars, so there is never a moment with two: the new one
 * waits under a name Fabric ignores, and the old one is put back if anything goes wrong.
 */
public final class Swap {
    private Swap() { }

    private static final int TRIES = 60;
    private static final long WAIT_MS = 500;

    /** Arguments: the game's process id, the old jar, the downloaded jar, where the new jar goes. */
    public static void main(String[] args) throws Exception {
        var game = ProcessHandle.of(Long.parseLong(args[0]));
        if (game.isPresent()) try {
            game.get().onExit().get(5, TimeUnit.MINUTES);
        } catch (java.util.concurrent.TimeoutException stillOpen) {
            return;
        }
        swap(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
    }

    static void swap(Path old, Path download, Path target) throws IOException, InterruptedException {
        Path waiting = target.resolveSibling(target.getFileName() + ".new"), aside = old.resolveSibling(old.getFileName() + ".old");
        Files.copy(download, waiting, StandardCopyOption.REPLACE_EXISTING);
        try {
            for (int i = 1; ; i++) try {
                move(old, aside);
                break;
            } catch (IOException locked) {
                // The lock can outlive the game by a moment, or a virus scanner may be reading the jar.
                if (i == TRIES) throw locked;
                Thread.sleep(WAIT_MS);
            }
            try {
                move(waiting, target);
            } catch (IOException e) {
                move(aside, old);
                throw e;
            }
        } finally {
            Files.deleteIfExists(waiting);
        }
        Files.deleteIfExists(aside);
        Files.deleteIfExists(download);
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
