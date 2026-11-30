package dev.ninetwofive.permissions.storage;

/** Storage could not be read or written. */
public final class StorageException extends RuntimeException {

    /**
     * Creates the exception.
     *
     * @param message what failed
     * @param cause   the underlying error
     */
    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
