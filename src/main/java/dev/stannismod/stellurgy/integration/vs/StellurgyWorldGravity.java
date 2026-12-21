package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.environment.PointMassGravity;
import dev.stannismod.stellurgy.space.CellGravity;
import dev.stannismod.stellurgy.space.WorldProviderSpaceSlot;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.config.VSConfig;

import javax.annotation.Nullable;

/**
 * The gravity vector a ship feels in a given world, in the units the physics solver spends.
 *
 * <h2>Why this exists</h2>
 *
 * <p>The engine applies ONE gravity vector to every craft in every world. A planet's own
 * gravitational multiplier never reached it, so a tier-2 ship felt Earth gravity on the Moon, on a
 * gas giant and in the void of a space cell alike — and the only reason ships did not visibly fall
 * wrong was that the flight controller's feed-forward happened to cancel exactly what the solver was
 * about to add. That is a coincidence holding up a mechanic, not a mechanic.</p>
 *
 * <p>Thrust-to-weight, hover cost, braking authority and stopping distance are all statements ABOUT a
 * gravity field. Until the field varies, none of them can be designed — only invented.</p>
 *
 * <h2>One function, two callers, on purpose</h2>
 *
 * <p>The solver asks this when it applies gravity, and the flight computer asks it when it feeds
 * gravity forward. They MUST agree: the controller cancels what the solver adds, so two answers would
 * make a hovering craft climb or sink by their difference. Correcting gravity in the controller alone
 * was the rejected alternative for exactly this reason — it would leave every hull without a flight
 * computer at Earth gravity, and put the knowledge of what gravity IS in two places.</p>
 *
 * <h2>The three cases</h2>
 *
 * <ul>
 *   <li><b>A space cell</b> — the framing body's captured law, felt radially about the world's
 *       origin, where the body sits: the surface value at and below the body's radius, the inverse
 *       square of the distance above it (C24 BODY-19). A cell with no law — void, hyperspace, a
 *       body that is not a sphere — is weightless. One g is the engine's own, in the world's own
 *       blocks: the same per-block metric the force path converts thrust with, so a craft's
 *       thrust-to-weight reads the same in a cell as on the body itself.</li>
 *   <li><b>A registered Stellurgy world</b> — the configured vector scaled by that body's own law
 *       at the asked position: its stated surface multiplier, falling off with altitude as its
 *       radius says — the same number the rocket tier has always flown by, now with the height in
 *       it.</li>
 *   <li><b>Anything else</b> — the configured vector, unchanged. A vanilla or foreign world behaves
 *       exactly as it did before this existed, which is what makes this safe to apply to every craft
 *       rather than only to ours.</li>
 * </ul>
 *
 * <p>Scaling the CONFIGURED vector rather than a constant of our own is deliberate: it keeps one
 * source for what a standard gravity is worth, so the config still means what it says, and any X/Z
 * component somebody sets is carried through instead of silently dropped.</p>
 */
public final class StellurgyWorldGravity {

    private StellurgyWorldGravity() {}

    /** Nothing to fall towards. Allocated once; callers must not mutate what they are handed — it is
     *  handed out as the read-only {@code Vector3dc}. Effectively final, process lifetime: built once
     *  at class initialisation. */
    private static final Vector3dc WEIGHTLESS = new Vector3d();

    /**
     * The gravity vector for {@code world}, in blocks per wall-second squared — the position-less
     * read: the law's value at the body's surface, the dimension baseline. See
     * {@link #of(World, Vec3d)}.
     */
    public static Vector3dc of(World world) {
        return of(world, null);
    }

    /**
     * The gravity vector for {@code world} at {@code position} (world blocks, the world's own
     * metric), in blocks per wall-second squared — the same units the engine's configured vector is
     * in, because it is that vector scaled.
     *
     * <p>A null world gets the configured vector: this is called from inside the physics step, and
     * a craft with no world to ask about is one whose gravity should not suddenly change. A null
     * position is the position-less read — a body's surface value in a body's own dimension, and
     * REFUSED in a cell, where the field is radial and has no vector without a place to name.</p>
     */
    public static Vector3dc of(World world, @Nullable Vec3d position) {
        if (world == null) {
            return VSConfig.gravity();
        }
        if (world.provider instanceof WorldProviderSpaceSlot) {
            // A cell: the framing body's captured law, felt radially about the world's origin,
            // where the body sits. The world's block coords are the distance from it, one chart
            // block (250 m) at a time.
            PointMassGravity law = CellGravity.lawFor(world);
            if (law == null) {
                return WEIGHTLESS;
            }
            if (position == null) {
                throw new IllegalStateException("a cell's gravity is radial: it has no vector"
                        + " without a position (dimension " + world.provider.getDimension() + ")");
            }
            double distanceBlocks = Math.sqrt(position.x * position.x
                    + position.y * position.y + position.z * position.z);
            if (distanceBlocks == 0d) {
                // At the body's own centre every direction is equally down, so none is — the
                // honest symmetric cancellation, the same nothing a lawless cell answers.
                return new Vector3d();
            }
            double perG = law.perGAt(distanceBlocks * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);
            double magnitude = VSConfig.gravity().length() * perG;
            return new Vector3d(position.x, position.y, position.z).normalize().mul(-magnitude);
        }
        // The null-returning lookup, never the lenient one: the lenient form answers with Earth's
        // properties for any dimension it does not know, which would quietly give a foreign mod's
        // world our idea of gravity instead of leaving it alone. Earth itself reaches the same
        // answer through the fallback below, since its multiplier is one.
        DimensionProperties properties = DimensionManager.getInstance()
                .getDimensionPropertiesOrNull(world.provider.getDimension());
        if (properties == null) {
            return VSConfig.gravity();
        }
        float multiplier = properties.getGravitationalMultiplier();
        if (multiplier < 0.0f || Float.isNaN(multiplier)) {
            // A body configured with nonsense would otherwise invert or NaN the force, and a NaN
            // reaches the solver as a craft that vanishes rather than as a number anybody can read.
            return VSConfig.gravity();
        }
        double perG = position == null ? multiplier
                : properties.gravityMultiplierAtAltitude(position.y);
        return VSConfig.gravity().mul(perG, new Vector3d());
    }
}
