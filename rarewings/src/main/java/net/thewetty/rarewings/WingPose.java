package net.thewetty.rarewings;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where each wing piece sits. The same movement as in DragonWings.
 *
 * Written in the wearer's own space: +x is their right, +y up, +z behind them, from the feet. One piece is 24 model
 * pixels (1.5 blocks) long before scaling, with its hinge at the model centre.
 */
final class WingPose {
    static final float PIECE = 24f / 16f;
    private static final float NECK = 1.406f;

    private WingPose() {}

    /**
     * From the feet to a wing piece.
     *
     * @param side  +1 for the right wing, -1 for the left
     * @param apart how far each hinge is from the spine. Wider when there is a backpack in between
     */
    static Matrix4f piece(int side, boolean tip, double phase, double strength, boolean sneaking, Matrix4f lying, float scale, float apart) {
        float flap = (float) (Math.sin(phase) * strength);
        float tipFlap = (float) (Math.sin(phase - 0.9) * strength);
        // A sneaking player's back leans forward from the neck, and the wings lean with it.
        Matrix4f m = new Matrix4f(lying).translate(0, sneaking ? 1.094f : NECK, 0);
        if (sneaking) {
            m.rotateX((float) Math.toRadians(-28.6));
        }
        m.translate(side * apart, 1.25f - NECK, 0.17f);
        // Sweep backwards, then lift the leading bone.
        m.rotateY((float) Math.toRadians(-side * (28 + 22 * flap)));
        m.rotateZ((float) Math.toRadians(side * (32 + 6 * flap)));
        if (tip) {
            m.translate(side * PIECE * scale, 0, 0);
            m.rotateY((float) Math.toRadians(-side * (10 + 18 * tipFlap)));
            m.rotateZ((float) Math.toRadians(-side * (48 - 6 * tipFlap)));
        }
        return m.scale(scale);
    }

    /** For a display riding the player: it sits at the top of the hitbox, and the game turns items half way round. */
    static Matrix4f forDisplay(Matrix4f piece, float height) {
        return new Matrix4f().rotateY((float) Math.PI).translate(0, -height, 0).mul(piece).rotateY((float) -Math.PI);
    }

    /** A spot on a wing piece: 0 is its hinge and 1 its far end, and down is how far below the bone, in the same measure. */
    static Vector3f spot(Matrix4f piece, int side, float along, float down) {
        return piece.transformPosition(new Vector3f(side * PIECE * along, -PIECE * down, 0));
    }

    /** The same tilt the game gives a swimming or crawling player's body. */
    static Matrix4f lying(float amount, boolean inWater, float pitch, boolean swimPose) {
        Matrix4f m = new Matrix4f();
        if (amount > 0) {
            m.rotateX((float) Math.toRadians(amount * (inWater ? -90f - pitch : -90f)));
            if (swimPose) {
                m.translate(0, -1f, 0.3f);
            }
        }
        return m;
    }
}
