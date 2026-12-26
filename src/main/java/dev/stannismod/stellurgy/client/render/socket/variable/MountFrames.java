package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.SocketFrame;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;

/**
 * Mount frame math for variable turret sockets, matching RendererTurret's GL hierarchy exactly:
 * translate to controller centre, glRotate(-yaw, 0, 1, 0), then glRotate(pitch, 1, 0, 0).
 *
 * <p>Consequences pinned by the laws: local +Z maps to the mechanism aim direction
 * (-sin(yaw)cos(pitch), -sin(pitch), cos(yaw)cos(pitch)) for every yaw and pitch including straight up
 * at pitch -90, and YAW's horizontal up (0, 1, 0) stays (0, 1, 0). CAPTURE_NORMALIZED is refused here
 * because a variable mount frame never carries a hidden normalized origin.
 */
public final class MountFrames {

    private MountFrames() {
    }

    public static double[] mapVector(SocketFrame frame, double yawDeg, double pitchDeg,
                                     double x, double y, double z) {
        requireFinite(yawDeg, "yawDeg");
        requireFinite(pitchDeg, "pitchDeg");
        requireFinite(x, "x");
        requireFinite(y, "y");
        requireFinite(z, "z");
        if (frame == null) {
            throw new IllegalArgumentException("frame: must be non-null");
        }
        switch (frame) {
            case CHASSIS:
                return new double[]{x, y, z};
            case YAW:
                return rotateYawByMount(yawDeg, x, y, z);
            case PITCH:
                double[] pitched = rotatePitch(pitchDeg, x, y, z);
                return rotateYawByMount(yawDeg, pitched[0], pitched[1], pitched[2]);
            default:
                throw new IllegalArgumentException("frame: " + frame
                        + " is not a rotation-only variable mount frame");
        }
    }

    /** Linear rotation about the controller centre: points and vectors share the same map. */
    public static double[] mapPoint(SocketFrame frame, double yawDeg, double pitchDeg,
                                    double x, double y, double z) {
        return mapVector(frame, yawDeg, pitchDeg, x, y, z);
    }

    /** Fragment-local point mapped by socket.mapLocal then by the socket's mount frame. */
    public static double[] mapSocketLocalPoint(SocketSpec socket, double yawDeg, double pitchDeg,
                                               double px, double py, double pz) {
        if (socket == null) {
            throw new IllegalArgumentException("socket: must be non-null");
        }
        double[] q = socket.mapLocal(px, py, pz);
        return mapPoint(socket.getFrame(), yawDeg, pitchDeg, q[0], q[1], q[2]);
    }

    /** Fragment-local basis vector (right, up, forward components) mapped into render mount space. */
    public static double[] mapSocketLocalVector(SocketSpec socket, double yawDeg, double pitchDeg,
                                                double vx, double vy, double vz) {
        if (socket == null) {
            throw new IllegalArgumentException("socket: must be non-null");
        }
        double[] right = socket.getRight();
        double[] up = socket.getUp();
        double[] forward = socket.getForward();
        double x = right[0] * vx + up[0] * vy + forward[0] * vz;
        double y = right[1] * vx + up[1] * vy + forward[1] * vz;
        double z = right[2] * vx + up[2] * vy + forward[2] * vz;
        return mapVector(socket.getFrame(), yawDeg, pitchDeg, x, y, z);
    }

    /** Unit bore direction in controller-local render space for this yaw and pitch. */
    public static double[] aimDirection(double yawDeg, double pitchDeg) {
        return mapVector(SocketFrame.PITCH, yawDeg, pitchDeg, 0.0D, 0.0D, 1.0D);
    }

    /** R_y(-yaw) applied to v: GL glRotate(-yaw, 0, 1, 0) column vector. */
    private static double[] rotateYawByMount(double yawDeg, double x, double y, double z) {
        double rad = Math.toRadians(yawDeg);
        double c = Math.cos(rad);
        double s = Math.sin(rad);
        return new double[]{c * x - s * z, y, s * x + c * z};
    }

    /** R_x(pitch) applied to v: GL glRotate(pitch, 1, 0, 0) column vector. */
    private static double[] rotatePitch(double pitchDeg, double x, double y, double z) {
        double rad = Math.toRadians(pitchDeg);
        double c = Math.cos(rad);
        double s = Math.sin(rad);
        return new double[]{x, c * y - s * z, s * y + c * z};
    }

    private static void requireFinite(double v, String name) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            throw new IllegalArgumentException(name + ": must be finite");
        }
    }
}
