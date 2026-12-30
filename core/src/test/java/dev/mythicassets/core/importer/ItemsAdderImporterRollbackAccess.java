package dev.mythicassets.core.importer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

public final class ItemsAdderImporterRollbackAccess {
    private ItemsAdderImporterRollbackAccess() {}

    public static ItemsAdderImporter.ImportReport runWithFailOnNthMove(
        Path iaRoot,
        Path packsDir,
        ItemsAdderImporter.ImportOptions options,
        int failOnMoveIndex
    ) throws IOException {
        AtomicInteger moves = new AtomicInteger();
        return ItemsAdderImporter.run(iaRoot, packsDir, true, options, (src, dst) -> {
            if (moves.incrementAndGet() == failOnMoveIndex) {
                throw new IOException("simulated disk failure on move #" + failOnMoveIndex);
            }
            Files.move(src, dst);
        });
    }
}
