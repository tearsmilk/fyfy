package me.tearsmilk.chestfy.storage;

import java.util.UUID;

/** The file exists but cannot be read safely. It is left as it is and the storage stays closed. */
public final class BrokenStorageException extends Exception {

    private static final long serialVersionUID = 1L;

    BrokenStorageException(UUID owner, Throwable cause) {
        super("storage of " + owner + ": " + cause.getMessage(), cause);
    }
}
