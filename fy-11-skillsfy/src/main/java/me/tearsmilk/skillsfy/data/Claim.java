package me.tearsmilk.skillsfy.data;

/** An item that waits for the player. Never changes. */
public final class Claim {

    public final String id;
    /** Text of util.ItemCodec. */
    public final String item;
    /** What it is for, a short code for the texts ("level:mining:10"). */
    public final String reason;
    public final long time;

    public Claim(String id, String item, String reason, long time) {
        this.id = id;
        this.item = item;
        this.reason = reason;
        this.time = time;
    }

    String write() {
        return id + "|" + time + "|" + reason.replace('|', ' ').replace('\n', ' ') + "|" + item;
    }

    static Claim read(String line) {
        String[] p = line.split("\\|", 4);
        return new Claim(p[0], p[3], p[2], Long.parseLong(p[1]));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Claim && ((Claim) o).id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
