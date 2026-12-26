package me.tearsmilk.startyfy.auth;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Takes the accounts of AuthMe (SQLite, table "authme", hash SHA256, its default) over. The passwords stay valid.
 * Accounts with another hash are taken over without a password: the name stays closed for strangers. */
final class AuthMeImport {

    private AuthMeImport() {}

    /** @param closed gets the names whose password cannot be read. @return taken over, known here already, impossible to use */
    static int[] run(File file, Accounts to, java.util.List<String> closed) throws SQLException, IOException, ClassNotFoundException {
        int[] out = new int[3];
        Class.forName("org.sqlite.JDBC"); // every server brings it
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.getPath()); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT * FROM authme")) {
            while (r.next()) {
                String name = r.getString("realname");
                if (name == null || name.isEmpty() || name.equals("Player")) { // old records do not know the capital letters
                    name = r.getString("username");
                }
                String hash = r.getString("password");
                if (name == null || !name.matches("\\S{1,40}")) {
                    out[2]++;
                    continue;
                }
                String regIp = text(r, "regip");
                String ip = text(r, "ip");
                boolean good = hash != null && hash.matches("\\$SHA\\$[^$\\s]+\\$[0-9a-fA-F]{64}");
                boolean added = to.create(new Account(name, good ? hash : "reset:" + (ip.isEmpty() ? "?" : ip), regIp.isEmpty() ? "?" : regIp, number(r, "regdate"), ip.isEmpty() ? "?" : ip, number(r, "lastlogin")));
                if (added && !good) {
                    closed.add(name);
                } else {
                    out[added ? 0 : 1]++;
                }
            }
        }
        return out;
    }

    private static String text(ResultSet r, String column) {
        try {
            String s = r.getString(column);
            return s == null ? "" : s;
        } catch (SQLException e) {
            return "";
        }
    }

    private static long number(ResultSet r, String column) {
        try {
            return r.getLong(column);
        } catch (SQLException e) {
            return 0;
        }
    }
}
