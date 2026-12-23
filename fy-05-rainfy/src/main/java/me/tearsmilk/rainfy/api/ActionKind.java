package me.tearsmilk.rainfy.api;

/** What an action needs. It decides who it runs for and on which thread. */
public enum ActionKind {
    /** Needs a player. In moments without one it runs for every player in the rain. Player's thread. */
    PLAYER,
    /** Needs a location: that of the drop, otherwise of the player (or of every player). Thread of that place. */
    PLACE,
    /** Needs nothing and runs once. Any thread: use the scheduler for world access. */
    SERVER
}
