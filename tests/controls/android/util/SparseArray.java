package android.util;

import java.util.ArrayList;
import java.util.TreeMap;

public class SparseArray<E> {
    private final TreeMap<Integer, E> map = new TreeMap<>();

    public int size() { return map.size(); }
    public E get(int key) { return map.get(key); }
    public void put(int key, E v) { map.put(key, v); }
    public void remove(int key) { map.remove(key); }
    public void clear() { map.clear(); }
    public E valueAt(int i) { return new ArrayList<>(map.values()).get(i); }
    public int keyAt(int i) { return new ArrayList<>(map.keySet()).get(i); }
}
