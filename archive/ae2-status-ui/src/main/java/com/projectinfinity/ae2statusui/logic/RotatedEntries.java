package com.projectinfinity.ae2statusui.logic;

import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A view of a map's entries that starts iterating at a given position and wraps round. */
public final class RotatedEntries {
    private RotatedEntries() {
    }

    public static <K, V> Set<Map.Entry<K, V>> of(Map<K, V> map, Set<Map.Entry<K, V>> entries, int start) {
        if (entries.size() <= 1) {
            return entries;
        }
        List<Map.Entry<K, V>> order = new ArrayList<>(entries);
        Collections.rotate(order, -Math.floorMod(start, order.size()));
        return new AbstractSet<>() {
            @Override
            public Iterator<Map.Entry<K, V>> iterator() {
                Iterator<Map.Entry<K, V>> it = order.iterator();
                return new Iterator<>() {
                    private Map.Entry<K, V> last;

                    @Override
                    public boolean hasNext() {
                        return it.hasNext();
                    }

                    @Override
                    public Map.Entry<K, V> next() {
                        return last = it.next();
                    }

                    @Override
                    public void remove() {
                        if (last == null) {
                            throw new IllegalStateException();
                        }
                        map.remove(last.getKey());
                        last = null;
                    }
                };
            }

            @Override
            public int size() {
                return order.size();
            }
        };
    }
}
