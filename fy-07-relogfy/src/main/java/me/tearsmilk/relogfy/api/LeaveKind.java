package me.tearsmilk.relogfy.api;

/** How a player left the server. */
public enum LeaveKind {
    /** The player closed the connection himself. */
    QUIT,
    /** The client stopped answering. */
    TIMEOUT,
    /** The connection broke with an error (told apart only on Paper and its forks). */
    ERROR,
    KICK
}
