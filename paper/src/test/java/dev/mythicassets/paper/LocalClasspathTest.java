package dev.mythicassets.paper;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalClasspathTest {

    @Test
    void localTargetJarIsLoadableWhenPresent() throws ClassNotFoundException {
        String libsDirProp = System.getProperty("mythicassets.localLibsDir", "");
        Path targetJar = libsDirProp.isBlank() ? Path.of("missing") : Path.of(libsDirProp, "target.jar");

        Assumptions.assumeTrue(
            Files.isRegularFile(targetJar),
            "Optional local-libs/target.jar not present; skipping local classpath check."
        );

        Class<?> customStack = Class.forName(
            "dev.lone.itemsadder.api.CustomStack",
            false,
            getClass().getClassLoader()
        );
        assertEquals("dev.lone.itemsadder.api.CustomStack", customStack.getName());
    }
}
