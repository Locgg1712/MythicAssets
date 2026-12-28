package dev.mythicassets.core.loader;

/**
 * Abstraction for verifying Minecraft material names on both Paper runtime and offline tests.
 */
@FunctionalInterface
public interface MaterialCatalog {
    boolean isValidMaterial(String name);
}
