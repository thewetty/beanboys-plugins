package net.thewetty.beanbank;

/** The bank said no, for a reason the player can read. Nothing was changed. */
final class Refused extends RuntimeException {
    Refused(String message) {
        super(message, null, false, false);
    }
}
