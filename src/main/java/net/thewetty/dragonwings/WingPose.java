package net.thewetty.dragonwings;

import org.joml.Matrix4f;

/**
 * Works out where each of the four wing pieces sits.
 *
 * The pose is written in the wing model's own space: +x is the wearer's right,
 * +y is up and +z is behind them. The game turns item displays half way round
 * after applying the matrix, so the matrix is wrapped in half turns to match.
 * One wing piece is 24 model pixels (1.5 blocks) long before scaling, with its
 * hinge at the model centre.
 */
final class WingPose {
    static final float PIECE = 24f / 16f;

    private WingPose() {}

    /**
     * @param side  +1 for the right wing, -1 for the left
     * @param tip   true for the outer piece, false for the inner one
     * @param phase position in the flap cycle, in radians
     */
    static Matrix4f matrix(int side, boolean tip, double phase, double strength,
                           boolean sneaking, float scale) {
        float flap = (float) (Math.sin(phase) * strength);
        float tipFlap = (float) (Math.sin(phase - 0.9) * strength);

        // Displays ride at the top of the head, so come down to the shoulder blades.
        float y = sneaking ? -0.50f : -0.55f;
        float z = sneaking ? 0.32f : 0.17f;

        Matrix4f m = new Matrix4f().rotateY((float) Math.PI).translate(side * 0.10f, y, z);
        if (sneaking) {
            m.rotateX((float) Math.toRadians(25));
        }
        // Sweep backwards, then lift the leading bone.
        m.rotateY((float) Math.toRadians(-side * (28 + 22 * flap)));
        m.rotateZ((float) Math.toRadians(side * (32 + 6 * flap)));
        if (tip) {
            m.translate(side * PIECE * scale, 0, 0);
            m.rotateY((float) Math.toRadians(-side * (10 + 18 * tipFlap)));
            m.rotateZ((float) Math.toRadians(-side * (48 - 6 * tipFlap)));
        }
        return m.scale(scale).rotateY((float) -Math.PI);
    }
}
