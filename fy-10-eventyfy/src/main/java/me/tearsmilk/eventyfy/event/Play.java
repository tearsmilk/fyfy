package me.tearsmilk.eventyfy.event;

/**
 * What happens on the mountain of an event: loot, dangers, the big prize. The service calls it on the region thread of the
 * place unless a method says otherwise. One object serves all events of its type; what belongs to one event lies in
 * {@link Volcano#eruption}.
 */
public interface Play {

    /** RUMBLE begins: the mountain stands. */
    void prepare(Volcano v);

    /** ERUPTION begins and lasts so many ticks. */
    void start(Volcano v, int ticks);

    /** COOLING begins and lasts so many ticks: the last loot, the big prize. */
    void cooling(Volcano v, int ticks);

    /** Asked every second in COOLING, any thread: nothing is left to fight for, the phase may end early. */
    boolean finished(Volcano v);

    /**
     * Before the mountain sinks, in any phase from GROWTH on: remove everything, settle the prize. Safe to call twice and
     * without {@link #prepare}. While the server stops it is called on the disabling thread: on Folia neither blocks nor
     * entities may be touched then.
     */
    void end(Volcano v, boolean aborted);

    /** Every second on the GLOBAL thread from COUNTDOWN to SINKING: weather, noises and lights around the place. */
    void second(Volcano v);
}
