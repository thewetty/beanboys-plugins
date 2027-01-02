package net.thewetty.dragonwings;

import org.joml.Matrix4f;
import org.joml.Vector3f;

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
     * @param own    true for the pair that only the wearer is sent. It folds a little less far back, so that their eyes
     *               are always in front of it, where that pair has nothing to see
     */
    static Matrix4f matrix(int side, boolean tip, double phase, double strength,
                           boolean sneaking, float height, Matrix4f lying, float scale, boolean own) {
        float flap = (float) (Math.sin(phase) * strength);
        float tipFlap = (float) (Math.sin(phase - 0.9) * strength);

        // Shoulder blades, measured up from the feet of a standing player.
        float y = sneaking ? 1.00f : 1.25f;
        float z = sneaking ? 0.32f : 0.17f;

        // From the feet to the shoulder.
        Matrix4f m = new Matrix4f().translate(side * 0.10f, y, own ? z + OWN_BACK : z);
        if (sneaking) {
            m.rotateX((float) Math.toRadians(25));
        }
        // Sweep backwards, then lift the leading bone.
        sweep(m, side, 28 + 22 * flap, sneaking, own);
        m.rotateZ((float) Math.toRadians(side * (32 + 6 * flap)));
        if (tip) {
            m.translate(side * PIECE * scale, 0, 0);
            sweep(m, side, 10 + 18 * tipFlap, sneaking, own);
            m.rotateZ((float) Math.toRadians(-side * (48 - 6 * tipFlap)));
        }
        // Displays ride at the top of the hitbox, so come down to the feet first.
        m = new Matrix4f().rotateY((float) Math.PI).translate(0, -height, 0).mul(lying).mul(m);
        return m.scale(scale).rotateY((float) -Math.PI);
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

    /** One pixel of the player model, in blocks. */
    private static final float PIXEL = 0.9375f / 16f;

    /**
     * A backpack, whose model is drawn around the wearer's neck. The player's back is 2 pixels behind the neck.
     *
     * With an elytra on, the backpack rests on the outside of the folded wings, which are 3 pixels thick and hang
     * at 15 degrees (40 when sneaking). In flight the wings open sideways and leave the back free, so the backpack
     * goes back against it, and lower down, because a flying player's head is bent back.
     *
     * @param elytra whether the wearer has an elytra on
     * @param spread how far the elytra is open, from 0 (folded) to 1
     * @param flight 0 on the ground, 1 when gliding
     */
    static Matrix4f backpack(boolean sneaking, float height, Matrix4f lying, boolean elytra, float spread, float flight) {
        Matrix4f m = new Matrix4f().rotateY((float) Math.PI).translate(0, -height, 0).mul(lying)
                .translate(0, sneaking ? 1.094f : 1.406f, 0);
        if (elytra) {
            m.translate(0, 0, 2 * PIXEL)
                    .rotateX((float) Math.toRadians(sneaking ? -40 : -15 * (1 - spread)))
                    .translate(0, -4.2f * flight * PIXEL, (1 - 1.8f * spread) * PIXEL);
        } else if (sneaking) {
            m.rotateX((float) Math.toRadians(-28.6));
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

    /** How far the game opens a gliding player's elytra: fully when level or climbing, folded in a steep dive. */
    static float spread(double dx, double dy, double dz) {
        double speed = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return dy >= 0 || speed < 0.003 ? 1f : (float) (1 - Math.pow(-dy / speed, 1.5));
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
