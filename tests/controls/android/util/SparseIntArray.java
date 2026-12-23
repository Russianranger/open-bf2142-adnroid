package android.util;

import java.util.ArrayList;
import java.util.TreeMap;

public class SparseIntArray {
    private final TreeMap<Integer, Integer> map = new TreeMap<>();

    public int get(int key, int otherwise) { return map.getOrDefault(key, otherwise); }
    public void put(int key, int v) { map.put(key, v); }
    public void delete(int key) { map.remove(key); }
    public void clear() { map.clear(); }
    public int indexOfValue(int v) { return new ArrayList<>(map.values()).indexOf(v); }
}
