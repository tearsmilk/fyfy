package me.tearsmilk.auctionfy.core;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * One connection to the database, used by one thread. Every change is one transaction, and the first thing every one of them
 * does is to take the next number of changes: so they come one after the other, on all servers together. No Bukkit.
 */
public final class Db implements AutoCloseable {

    /** The database cannot be reached or has refused. Nothing has changed. */
    public static final class Trouble extends IOException {
        Trouble(Throwable why) {
            super(String.valueOf(why.getMessage()), why);
        }
    }

    public interface Opener {
        Connection open() throws SQLException;
    }

    public interface Work<T> {
        T run(Tx tx) throws SQLException;
    }

    public interface Row<T> {
        T of(ResultSet r) throws SQLException;
    }

    /** Inside of a transaction. */
    public final class Tx {
        /** The number of this change; rows it touches get it. */
        public final long rev;
        private long ids = -1;
        private boolean reading;

        private Tx(long rev) {
            this.rev = rev;
        }

        /** The next number for a new row, the same on all servers. */
        public long next() throws SQLException {
            update("UPDATE {p}meta SET v = v + 1 WHERE k = 'id'");
            ids = one("SELECT v FROM {p}meta WHERE k = 'id'", r -> r.getLong(1));
            return ids;
        }

        public int update(String sql, Object... args) throws SQLException {
            try (PreparedStatement s = prepare(sql, args)) {
                return s.executeUpdate();
            }
        }

        public <T> List<T> all(String sql, Row<T> row, Object... args) throws SQLException {
            try (PreparedStatement s = prepare(sql, args); ResultSet r = s.executeQuery()) {
                List<T> out = new ArrayList<>();
                while (r.next()) {
                    out.add(row.of(r));
                }
                return out;
            }
        }

        /** Null when there is none. */
        public <T> T one(String sql, Row<T> row, Object... args) throws SQLException {
            List<T> all = all(sql, row, args);
            return all.isEmpty() ? null : all.get(0);
        }

        private PreparedStatement prepare(String sql, Object... args) throws SQLException {
            PreparedStatement s = connection.prepareStatement(sql.replace("{p}", prefix).replace("{lock}", lite || reading ? "" : " FOR UPDATE"));
            for (int i = 0; i < args.length; i++) {
                s.setObject(i + 1, args[i] instanceof Boolean b ? (Object) (b ? 1 : 0) : args[i] instanceof java.util.UUID u ? u.toString() : args[i]);
            }
            return s;
        }
    }

    private static final String[] TABLES = {
        "meta (k VARCHAR(32) NOT NULL PRIMARY KEY, v BIGINT NOT NULL)",
        "ops (k VARCHAR(120) NOT NULL PRIMARY KEY, time BIGINT NOT NULL)",
        "lots (id BIGINT NOT NULL PRIMARY KEY, rev BIGINT NOT NULL, state INT NOT NULL, bids INT NOT NULL, server VARCHAR(32) NOT NULL, pebble INT NOT NULL, hold BIGINT NOT NULL, "
            + "seller VARCHAR(36) NOT NULL, seller_name VARCHAR(40) NOT NULL, item MEDIUMBLOB NOT NULL, amount INT NOT NULL, whole INT NOT NULL, price BIGINT NOT NULL, step BIGINT NOT NULL, "
            + "ladder MEDIUMTEXT NOT NULL, created BIGINT NOT NULL, ends BIGINT NOT NULL, keep BIGINT NOT NULL)",
        "box (id BIGINT NOT NULL PRIMARY KEY, rev BIGINT NOT NULL, state INT NOT NULL, server VARCHAR(32) NOT NULL, pebble INT NOT NULL, owner VARCHAR(36) NOT NULL, owner_name VARCHAR(40) NOT NULL, "
            + "item MEDIUMBLOB NOT NULL, amount INT NOT NULL, kind INT NOT NULL, until BIGINT NOT NULL)",
        "deals (id BIGINT NOT NULL PRIMARY KEY, lot BIGINT NOT NULL, server VARCHAR(32) NOT NULL, buyer VARCHAR(36) NOT NULL, buyer_name VARCHAR(40) NOT NULL, amount INT NOT NULL, coins BIGINT NOT NULL, "
            + "time BIGINT NOT NULL)",
        "due (id BIGINT NOT NULL PRIMARY KEY, who VARCHAR(36) NOT NULL, coins BIGINT NOT NULL, claimed VARCHAR(32) NOT NULL)",
        "notes (id BIGINT NOT NULL PRIMARY KEY, rev BIGINT NOT NULL, who VARCHAR(36) NOT NULL, kind INT NOT NULL, item MEDIUMBLOB NOT NULL, amount INT NOT NULL, coins BIGINT NOT NULL, "
            + "other VARCHAR(40) NOT NULL, time BIGINT NOT NULL, seen INT NOT NULL)",
        "moves (id BIGINT NOT NULL PRIMARY KEY, server VARCHAR(32) NOT NULL, who VARCHAR(36) NOT NULL, given INT NOT NULL, item MEDIUMBLOB NOT NULL, amount INT NOT NULL, nonce VARCHAR(64) NOT NULL)",
        "servers (name VARCHAR(32) NOT NULL PRIMARY KEY, token VARCHAR(40) NOT NULL, seen BIGINT NOT NULL)",
        "prefs (who VARCHAR(36) NOT NULL PRIMARY KEY, sound INT NOT NULL)"
    };
    private static final String[] INDEXES = {"lots (rev)", "lots (state, ends)", "box (rev)", "box (state, until)", "due (who)", "notes (rev)", "notes (who, seen)", "moves (server, who)"};

    private final Opener opener;
    private final boolean lite;
    private final String prefix;
    private Connection connection;

    /** @param lite a file on this server; else a database that several servers share */
    public Db(Opener opener, boolean lite, String prefix) {
        this.opener = opener;
        this.lite = lite;
        this.prefix = prefix;
    }

    public boolean lite() {
        return lite;
    }

    private void connect() throws SQLException {
        if (connection != null && (lite || connection.isValid(3))) {
            return;
        }
        drop();
        connection = opener.open();
        connection.setAutoCommit(true);
        if (lite) {
            exec("PRAGMA journal_mode = WAL", "PRAGMA synchronous = FULL", "PRAGMA busy_timeout = 5000");
        } else {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        }
        for (String t : TABLES) {
            exec("CREATE TABLE IF NOT EXISTS " + prefix + t + (lite ? "" : " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"));
        }
        for (String i : INDEXES) {
            String name = prefix + i.replaceAll("[ (),]+", "_");
            try {
                exec("CREATE INDEX " + name + " ON " + prefix + i);
            } catch (SQLException e) {
                // it is there already
            }
        }
        exec((lite ? "INSERT OR IGNORE" : "INSERT IGNORE") + " INTO " + prefix + "meta (k, v) VALUES ('rev', 0), ('clean', 0), ('id', " + System.currentTimeMillis()
                + ")"); // numbers of a new database are higher than those of any one before it: other plugins and the files of the players remember them
    }

    private void exec(String... all) throws SQLException {
        for (String sql : all) {
            try (java.sql.Statement s = connection.createStatement()) {
                s.execute(sql);
            }
        }
    }

    private void drop() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                // it was broken
            }
            connection = null;
        }
    }

    /**
     * All of it happens, or nothing.
     *
     * @param key unique for this change: when the connection breaks in the commit, it tells whether it has worked
     * @throws Trouble when it cannot be done; then nothing has changed
     */
    public synchronized <T> T change(String key, Work<T> work) throws Trouble {
        Throwable last = null;
        for (int i = 0; i < 3; i++) {
            boolean committing = false;
            T out = null;
            try {
                connect();
                exec(lite ? "BEGIN IMMEDIATE" : "START TRANSACTION");
                exec("UPDATE " + prefix + "meta SET v = v + 1 WHERE k = 'rev'");
                Tx tx = new Tx(rev());
                tx.update("INSERT INTO {p}ops (k, time) VALUES (?, ?)", key, System.currentTimeMillis());
                out = work.run(tx);
                committing = true;
                exec("COMMIT");
                return out;
            } catch (SQLException e) {
                last = e;
                if (undo(committing)) {
                    try {
                        if (committing && known(key)) {
                            return out; // only the answer was lost
                        }
                    } catch (SQLException again) {
                        last = again;
                        drop();
                    }
                }
            } catch (RuntimeException | Error e) {
                undo(false);
                throw e;
            }
        }
        throw new Trouble(last);
    }

    /** @return whether there is a connection to go on with */
    private boolean undo(boolean committing) {
        try {
            if (connection != null && !committing) {
                exec("ROLLBACK");
                return true;
            }
            drop();
            connect();
            return true;
        } catch (SQLException e) {
            drop();
            return false;
        }
    }

    private long rev() throws SQLException {
        try (java.sql.Statement s = connection.createStatement(); ResultSet r = s.executeQuery("SELECT v FROM " + prefix + "meta WHERE k = 'rev'")) {
            r.next();
            return r.getLong(1);
        }
    }

    private boolean known(String key) throws SQLException {
        try (PreparedStatement s = connection.prepareStatement("SELECT 1 FROM " + prefix + "ops WHERE k = ?")) {
            s.setString(1, key);
            try (ResultSet r = s.executeQuery()) {
                return r.next();
            }
        }
    }

    /** Only looks. {@link Tx#rev} is the number of the last change; rows that are newer may be seen as well. */
    public synchronized <T> T look(Work<T> work) throws Trouble {
        SQLException last = null;
        for (int i = 0; i < 2; i++) {
            try {
                connect();
                Tx tx = new Tx(rev());
                tx.reading = true;
                return work.run(tx);
            } catch (SQLException e) {
                last = e;
                drop();
            }
        }
        throw new Trouble(last);
    }

    /** Whether the change with this key has happened. */
    public boolean done(String key) throws Trouble {
        return look(tx -> tx.one("SELECT 1 FROM {p}ops WHERE k = ?", r -> true, key)) != null;
    }

    @Override
    public synchronized void close() {
        drop();
    }
}
