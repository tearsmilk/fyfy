package me.tearsmilk.chestfy.economy;

/** The economy plugin broke in the middle of a payment: the money may be gone or not, nobody can tell. */
public final class UnknownPaymentException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    UnknownPaymentException(Throwable cause) {
        super(String.valueOf(cause.getCause() == null ? cause : cause.getCause()), cause);
    }
}
