package me.tearsmilk.volcanofy.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Mistakes found in a file, each with the place where it is. Collected first, shown together. */
public final class Problems {

    /** The language texts are taken in, for example "ru_ru". */
    public final String language;
    private final List<String> list = Collections.synchronizedList(new ArrayList<>());

    public Problems(String language) {
        this.language = language;
    }

    public void add(String where, String what) {
        list.add(where + ": " + what);
    }

    public List<String> list() {
        synchronized (list) {
            return new ArrayList<>(list);
        }
    }
}
