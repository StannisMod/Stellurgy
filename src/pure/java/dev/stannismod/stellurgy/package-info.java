/**
 * The Minecraft-independent module of the mod.
 *
 * <p>Code under this source root (src/pure/java) compiles against a classpath that carries no
 * Minecraft, no Forge and no class of the main source tree, so a reference to any of them is
 * a compile error rather than a convention; the {@code checkModuleBoundary} build task holds
 * the same line at the import level, where a widened classpath could otherwise silence it.
 * Files here keep the packages they had in the main tree, so moving between the roots changes
 * no caller and no import.
 *
 * <p>At runtime the game's own libraries serve this code, so every third-party version pinned
 * for this root (see the {@code pureBoundary} configuration in build.gradle) must match what
 * Minecraft 1.12.2 ships, not the newest release of that library.
 */
package dev.stannismod.stellurgy;
