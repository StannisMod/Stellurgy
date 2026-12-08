package dev.stannismod.stellurgy.ship.archetype;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.universe.CellHash;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Pack-authored habitat and stock, applied to the universe rather than to loaded block worlds. */
public final class CraftLairRule {
    private final long minimumStellarDistanceUnits;
    private final double maximumStellarIrradianceEarths;
    private final Map<String, Integer> population;

    public CraftLairRule(long minimumStellarDistanceUnits, double maximumStellarIrradianceEarths,
                         Map<String, Integer> population) {
        if (minimumStellarDistanceUnits <= 0 || !Double.isFinite(maximumStellarIrradianceEarths)
                || maximumStellarIrradianceEarths <= 0)
            throw new IllegalArgumentException("invalid lair habitat quantities");
        Map<String, Integer> stock = new LinkedHashMap<>();
        population.forEach((id, count) -> {
            if (id == null || id.isEmpty() || count == null || count <= 0)
                throw new IllegalArgumentException("invalid lair population " + id);
            stock.put(id, count);
        });
        if (stock.isEmpty()) throw new IllegalArgumentException("lair population must name at least one archetype");
        this.minimumStellarDistanceUnits = minimumStellarDistanceUnits;
        this.maximumStellarIrradianceEarths = maximumStellarIrradianceEarths;
        this.population = Collections.unmodifiableMap(stock);
    }

    public Map<String, Integer> population() { return population; }

    public static CraftLairRule read(JsonObject json, CraftArchetypes archetypes) {
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            String key = entry.getKey();
            if (!key.equals("minimumStellarDistanceUnits") && !key.equals("maximumStellarIrradianceEarths") && !key.equals("population"))
                throw new IllegalArgumentException("unknown lair rule field " + key);
        }
        long distance = number(json, "minimumStellarDistanceUnits").longValueExact();
        double light = number(json, "maximumStellarIrradianceEarths").doubleValue();
        if (!json.has("population") || !json.get("population").isJsonObject())
            throw new IllegalArgumentException("lair population must be an object");
        Map<String, Integer> counts = new LinkedHashMap<>();
        JsonObject population = json.getAsJsonObject("population");
        for (Map.Entry<String, JsonElement> entry : population.entrySet()) {
            String id = entry.getKey();
            if (!archetypes.get(id).isPresent()) throw new IllegalArgumentException("unknown lair craft archetype " + id);
            counts.put(id, number(population, id).intValueExact());
        }
        return new CraftLairRule(distance, light, counts);
    }

    /** No primary-star substitution: a belt must name a star actually present in its system. */
    public boolean accepts(SystemBody body, StellarBody systemStar) {
        if (body.kind() != SystemBodyKind.ASTEROID_BELT || body.orbitalDistance() < minimumStellarDistanceUnits
                || systemStar == null) return false;
        StellarBody bound = null;
        List<StellarBody> members = AstronomicalBodyHelper.systemOf(systemStar);
        for (StellarBody member : members) {
            if (!Float.isFinite(member.getSize()) || member.getSize() <= 0 || member.getTemperature() <= 0)
                return false;
            if (member.getId() == body.starId()) bound = member;
        }
        if (bound == null) return false;
        double light = AstronomicalBodyHelper.getStellarBrightness(bound, body.orbitalDistance());
        return Double.isFinite(light) && light <= maximumStellarIrradianceEarths;
    }

    /** Body order is the universe catalogue's order, not a second generated coordinate catalogue. */
    public List<GalacticCoord> sites(long worldSeed, GalacticCoord systemAnchor, List<SystemBody> bodies,
                                    StellarBody systemStar, double density) {
        if (!Double.isFinite(density) || density < 0 || density > 1) throw new IllegalArgumentException("lair density outside [0,1]");
        if (density == 0) return Collections.emptyList();
        LinkedHashSet<GalacticCoord> sites = new LinkedHashSet<>();
        for (int index = 0; index < bodies.size(); index++) {
            SystemBody body = bodies.get(index);
            // LAIR separates this draw from every other canonical body-field draw.
            double draw = CellHash.norm(CellHash.ofBody(worldSeed, systemAnchor, index, 0x4C414952L));
            if (accepts(body, systemStar) && draw < density) sites.add(body.addressAt(0));
        }
        return Collections.unmodifiableList(new ArrayList<>(sites));
    }

    private static BigDecimal number(JsonObject json, String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("missing or nonnumeric lair field " + key);
        return new BigDecimal(value.getAsString());
    }
}
