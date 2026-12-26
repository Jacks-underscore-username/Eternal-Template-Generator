package com.author.example_mod.eternal;

import com.author.example_mod.eternal.storageFormats.Jsonb.*;

import java.util.*;

public class DataParser {

  public static JObject getKeys(N2Wrapper data, List<Value> path) {
    Map<Value, Value> results = new HashMap<>();
    for (Value key : data.getKeys().values) {
      List<Value> subPath = new ArrayList<>(List.copyOf(path));
      subPath.addFirst(key);
      results.put(new JString(key.toPlainString()), data.getKeys(subPath));
    }
    return new JObject(results);
  }

  public static JObject doesMethodExist(N2Wrapper data, List<Value> path) {
    Map<Value, Value> results = new HashMap<>();
    for (Value key : data.getKeys().values) {
      List<Value> subPath = new ArrayList<>(List.copyOf(path));
      subPath.addFirst(key);
      results.put(new JString(key.toPlainString()), new JBoolean(data.exists(subPath)));
    }
    return new JObject(results);
  }
}
