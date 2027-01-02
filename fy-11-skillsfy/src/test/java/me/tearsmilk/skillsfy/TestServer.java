package me.tearsmilk.skillsfy;

import org.bukkit.Bukkit;
import org.bukkit.Server;

import java.lang.reflect.Proxy;
import java.util.logging.Logger;

/** Just enough of a server for classes that ask Bukkit for a logger. */
public final class TestServer {

    private TestServer() {}

    public static synchronized void start() {
        if (Bukkit.getServer() == null) {
            Bukkit.setServer((Server) Proxy.newProxyInstance(TestServer.class.getClassLoader(), new Class<?>[] {Server.class}, (p, m, a) ->
                    m.getName().equals("getLogger") ? Logger.getLogger("test") : m.getReturnType() == String.class ? "test"
                            : m.getReturnType() == boolean.class ? (Object) false : m.getReturnType() == int.class ? (Object) 0 : null));
        }
    }
}
