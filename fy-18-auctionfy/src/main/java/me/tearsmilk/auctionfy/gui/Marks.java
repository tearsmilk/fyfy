package me.tearsmilk.auctionfy.gui;

import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;

/** The value of a mark another plugin has put on a thing. */
final class Marks {

    private Marks() {}

    static String value(PersistentDataContainerView data, NamespacedKey key) {
        for (PersistentDataType<?, ?> t : new PersistentDataType<?, ?>[] {PersistentDataType.STRING, PersistentDataType.INTEGER, PersistentDataType.LONG, PersistentDataType.BYTE, PersistentDataType.DOUBLE,
            PersistentDataType.FLOAT, PersistentDataType.SHORT}) {
            if (data.has(key, t)) {
                return String.valueOf(data.get(key, t));
            }
        }
        return "";
    }
}
