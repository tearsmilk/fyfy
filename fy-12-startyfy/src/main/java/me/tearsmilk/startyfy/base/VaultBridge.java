package me.tearsmilk.startyfy.base;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.economy.BuiltInEconomy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;

/** Offers our own money to other plugins through Vault. Every other economy plugin goes before us. */
final class VaultBridge {

    private final StartyFyPlugin plugin;
    private Object provider;
    private Constructor<?> answer;
    private Object yes;
    private Object no;

    VaultBridge(StartyFyPlugin plugin) {
        this.plugin = plugin;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void open() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            return;
        }
        try {
            ClassLoader loader = Bukkit.getPluginManager().getPlugin("Vault").getClass().getClassLoader();
            Class type = Class.forName("net.milkbowl.vault.economy.Economy", true, loader);
            Class<?> response = Class.forName("net.milkbowl.vault.economy.EconomyResponse", true, loader);
            Class<?> kind = Class.forName("net.milkbowl.vault.economy.EconomyResponse$ResponseType", true, loader);
            answer = response.getConstructor(double.class, double.class, kind, String.class);
            yes = kind.getField("SUCCESS").get(null);
            no = kind.getField("FAILURE").get(null);
            provider = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, m, a) -> call(self, m, a == null ? new Object[0] : a));
            Bukkit.getServicesManager().register(type, provider, plugin, ServicePriority.Lowest);
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.trouble("Vault", e);
        }
    }

    void close() {
        if (provider != null) {
            Bukkit.getServicesManager().unregister(provider);
            provider = null;
        }
    }

    private OfflinePlayer who(Object o) {
        return o instanceof OfflinePlayer ? (OfflinePlayer) o : o == null ? null : plugin.names().find(o.toString());
    }

    private Object call(Object self, Method m, Object[] a) throws ReflectiveOperationException {
        BuiltInEconomy money = plugin.economy().builtIn();
        OfflinePlayer p = a.length > 0 && !m.getName().equals("format") ? who(a[0]) : null;
        double sum = 0;
        for (Object o : a) {
            sum = o instanceof Double ? (Double) o : sum;
        }
        switch (m.getName()) {
            case "isEnabled":
                return plugin.isEnabled() && money.available();
            case "getName":
                return Brand.NAME;
            case "fractionalDigits":
                return 2;
            case "format":
                return new Money(plugin).show(sum);
            case "hasAccount":
            case "createPlayerAccount":
                return p != null;
            case "getBalance":
                return p == null ? 0D : money.balance(p);
            case "has":
                return p != null && money.balance(p) >= sum;
            case "withdrawPlayer":
            case "depositPlayer":
                boolean ok = p != null && (m.getName().startsWith("w") ? money.withdraw(p, sum) : money.deposit(p, sum));
                return answer.newInstance(ok ? sum : 0D, p == null ? 0D : money.balance(p), ok ? yes : no, ok ? null : "not enough money or no such player");
            case "hashCode":
                return System.identityHashCode(self);
            case "equals":
                return self == a[0];
            case "toString":
                return Brand.NAME + " money";
            default: // banks and names of the currency
                Class<?> r = m.getReturnType();
                return r == boolean.class ? (Object) false : r == String.class ? "" : r == java.util.List.class ? Collections.emptyList()
                        : r == answer.getDeclaringClass() ? answer.newInstance(0D, 0D, no, "no banks") : null;
        }
    }
}
