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
     * @param height the player's current hitbox height
     * @param lying  how the game tips the body over while swimming or crawling
     */
    static Matrix4f matrix(int side, boolean tip, double phase, double strength,
                           boolean sneaking, float height, Matrix4f lying, float scale) {
        float flap = (float) (Math.sin(phase) * strength);
        float tipFlap = (float) (Math.sin(phase - 0.9) * strength);

        // Shoulder blades, measured up from the feet of a standing player.
        float y = sneaking ? 1.00f : 1.25f;
        float z = sneaking ? 0.32f : 0.17f;

        // Displays ride at the top of the hitbox, so come down to the feet first.
        Matrix4f m = new Matrix4f().rotateY((float) Math.PI).translate(0, -height, 0)
                .mul(lying).translate(side * 0.10f, y, z);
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

    /** The teddy backpack, whose model is drawn around the wearer's neck. */
    static Matrix4f backpack(boolean sneaking, float height, Matrix4f lying) {
        Matrix4f m = new Matrix4f().rotateY((float) Math.PI).translate(0, -height, 0).mul(lying)
                .translate(0, sneaking ? 1.20f : 1.406f, sneaking ? 0.0f : 0f);
        if (sneaking) {
            m.rotateX((float) Math.toRadians(28.6));
        }
        return m.scale(0.9375f).rotateY((float) -Math.PI);
    }

    /**
     * The same tilt and bank the game gives a gliding player's body.
     *
     * @param ticks how long the player has been gliding
     * @param bank  angle between where they look and where they move, in radians
     */
    static Matrix4f gliding(int ticks, float pitch, float bank) {
        float amount = Math.min(1f, ticks * ticks / 100f);
        return new Matrix4f().rotateX((float) Math.toRadians(amount * (-90f - pitch))).rotateY(bank);
    }

    /** Matches the game's own sum for how far a gliding body rolls in a turn. */
    static float bank(double dx, double dz, double lookX, double lookZ) {
        double move = Math.hypot(dx, dz);
        double look = Math.hypot(lookX, lookZ);
        if (move < 0.003 || look < 0.003) {
            return 0f;
        }
        double dot = (dx * lookX + dz * lookZ) / (move * look);
        return (float) (Math.signum(dx * lookZ - dz * lookX) * Math.acos(Math.min(1, Math.abs(dot))));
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
