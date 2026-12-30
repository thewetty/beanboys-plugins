package net.thewetty.beanbank;

/** The database itself failed. The change was rolled back. */
final class BankException extends RuntimeException {
    BankException(String message, Throwable cause) {
        super(message, cause);
    }
}
