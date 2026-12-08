package dev.stannismod.stellurgy.ship.archetype;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** One server's archetype registry. Code additions and external files share the same definitions. */
public final class CraftArchetypes {
    private final Map<String, CraftArchetype> definitions = new LinkedHashMap<>();
    private final CraftConstruction construction = new CraftConstruction();

    public void registerMount(String id, CraftConstruction.Mount mount) { construction.registerMount(id, mount); }
    public void registerGenerator(String id, CraftConstruction.Generator generator) { construction.registerGenerator(id, generator); }

    /** Queue a generated physical craft; no missing id or failed build becomes a stock substitute. */
    public java.util.UUID assemble(net.minecraft.world.WorldServer world, net.minecraft.util.math.BlockPos origin, String id) {
        CraftArchetype definition = get(id).orElseThrow(() -> new IllegalArgumentException("unknown craft archetype " + id));
        return construction.build(world, origin, definition);
    }

    public void register(CraftArchetype definition) {
        Objects.requireNonNull(definition);
        if (definitions.containsKey(definition.id)) throw new IllegalArgumentException("duplicate craft archetype " + definition.id);
        definitions.put(definition.id, definition);
    }

    /** A malformed file or duplicate refuses the batch; an earlier file cannot leak out of that batch. */
    public void load(Path directory) throws IOException {
        Files.createDirectories(directory);
        List<Path> files;
        try (Stream<Path> entries = Files.list(directory)) {
            files = entries.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".json"))
                    .sorted().collect(Collectors.toList());
        }
        Map<String, CraftArchetype> candidate = new LinkedHashMap<>(definitions);
        for (Path file : files) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonElement root = new JsonParser().parse(reader);
                if (!root.isJsonObject()) throw new IllegalArgumentException("craft file must contain an object");
                CraftArchetype definition = CraftArchetype.read(root.getAsJsonObject());
                if (candidate.putIfAbsent(definition.id, definition) != null)
                    throw new IllegalArgumentException("duplicate craft archetype " + definition.id);
            } catch (RuntimeException malformed) {
                throw new IllegalArgumentException("Refused craft description " + file + "; no files from this batch were installed", malformed);
            }
        }
        definitions.clear();
        definitions.putAll(candidate);
    }

    public Optional<CraftArchetype> get(String id) {
        return Optional.ofNullable(definitions.get(id));
    }

    public Map<String, CraftArchetype> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(definitions));
    }
}
