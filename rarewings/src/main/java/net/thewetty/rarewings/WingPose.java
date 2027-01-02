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
     * @param own   true for the pair that only the wearer is sent. It folds a little less far back, so that their eyes
     *              are always in front of it, where that pair has nothing to see
     */
    static Matrix4f piece(int side, boolean tip, double phase, double strength, boolean sneaking, Matrix4f lying, float scale, float apart, boolean own) {
        float flap = (float) (Math.sin(phase) * strength);
        float tipFlap = (float) (Math.sin(phase - 0.9) * strength);
        // A sneaking player's back leans forward from the neck, and the wings lean with it.
        Matrix4f m = new Matrix4f().translate(0, sneaking ? 1.094f : NECK, 0);
        if (sneaking) {
            m.rotateX((float) Math.toRadians(-28.6));
        }
        m.translate(side * apart, 1.25f - NECK, own ? 0.17f + OWN_BACK : 0.17f);
        // Sweep backwards, then lift the leading bone.
        sweep(m, side, 28 + 22 * flap, sneaking, own);
        m.rotateZ((float) Math.toRadians(side * (32 + 6 * flap)));
        if (tip) {
            m.translate(side * PIECE * scale, 0, 0);
            sweep(m, side, 10 + 18 * tipFlap, sneaking, own);
            m.rotateZ((float) Math.toRadians(-side * (48 - 6 * tipFlap)));
        }
        return new Matrix4f(lying).mul(m).scale(scale);
    }

    /** The wearer's own wings sit this much further out, and their eyes stay at least this far in front of them. */
    private static final float OWN_BACK = 0.03f;
    private static final float OWN_CLEAR = 0.05f;

    /**
     * Folds a wing piece backwards. For the wearer's own pair it stops before the eyes would get behind the wing.
     * The heights also cover the moment of starting or ending a sneak, when the game moves the eyes and the top of the
     * hitbox before the server hears of it.
     */
    private static void sweep(Matrix4f m, int side, float degrees, boolean sneaking, boolean own) {
        if (own && !clear(m, side, degrees, sneaking)) {
            float low = 0;
            for (int i = 0; i < 8; i++) {
                float middle = (low + degrees) / 2;
                if (clear(m, side, middle, sneaking)) {
                    low = middle;
                } else {
                    degrees = middle;
                }
            }
            degrees = low;
        }
        m.rotateY((float) Math.toRadians(-side * degrees));
    }

    private static boolean clear(Matrix4f m, int side, float degrees, boolean sneaking) {
        Matrix4f back = new Matrix4f(m).rotateY((float) Math.toRadians(-side * degrees)).invert();
        return back.transformPosition(new Vector3f(0, sneaking ? 0.97f : 1.57f, 0)).z < -OWN_CLEAR
                && back.transformPosition(new Vector3f(0, sneaking ? 1.32f : 1.92f, 0)).z < -OWN_CLEAR;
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
