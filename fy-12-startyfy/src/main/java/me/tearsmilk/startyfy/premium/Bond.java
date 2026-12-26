package me.tearsmilk.startyfy.premium;

import java.util.UUID;

/** A name of this server that belongs to a licence for ever. */
public final class Bond {

    /** The name on this server, exactly. It stays the same when the licence is renamed. */
    public final String name;
    public final UUID licence;
    /** How the licence is called, as seen last. */
    public final String licenceName;
    public final long since;

    public Bond(String name, UUID licence, String licenceName, long since) {
        this.name = name;
        this.licence = licence;
        this.licenceName = licenceName;
        this.since = since;
    }
}
