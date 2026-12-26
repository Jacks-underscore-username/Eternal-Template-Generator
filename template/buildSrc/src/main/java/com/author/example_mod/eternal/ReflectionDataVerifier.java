package com.author.example_mod.eternal;

import com.author.example_mod.eternal.storageFormats.Jsonb.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Verifies that a reflectionData.n2 file matches freshly-scanned classpath data.
 * <p>
 * Loads the entire version tree from N2 in one decode pass, then compares
 * the two JObject trees entirely in memory (fast — no repeated file I/O).
 * <p>
 * Usage: call {@link #verify(N2Wrapper, String, JObject)} with the N2 wrapper,
 * the version string, and the freshly-scanned data for that version.
 * Returns a {@link VerificationResult} with all discrepancies found.
 */
public class ReflectionDataVerifier {

  // The 14 keys that identify a JObject as a class entry (leaf node)
  private static final Set<String> CLASS_KEYS = Set.of(
    "name", "superClass", "interfaces", "access", "isInterface", "isAbstract",
    "isEnum", "isAnnotation", "signature", "sourceFile", "fields", "methods",
    "innerClasses", "annotations"
  );

  public static class VerificationResult {
    public final List<String> missingPaths = new ArrayList<>();
    public final List<String> extraPaths = new ArrayList<>();
    public final List<String> valueMismatches = new ArrayList<>();
    public int classesChecked = 0;
    public int classesMatched = 0;
    public boolean pathOpsChecked = false;

    public boolean isOk() {
      return missingPaths.isEmpty() && extraPaths.isEmpty() && valueMismatches.isEmpty();
    }

    public String summary() {
      return String.format("Checked %d classes: %d matched, %d with issues%n",
          classesChecked, classesMatched, classesChecked - classesMatched) +
          String.format("  Missing from N2: %d%n", missingPaths.size()) +
          String.format("  Extra in N2:     %d%n", extraPaths.size()) +
          String.format("  Value mismatches: %d%n", valueMismatches.size()) +
          String.format("  Path ops verified: %s%n", pathOpsChecked ? "yes" : "no");
    }

    public String details(int maxPerCategory) {
      StringBuilder sb = new StringBuilder();
      sb.append(summary());
      if (!missingPaths.isEmpty()) {
        sb.append("\n--- Missing from N2 (expected but not found) ---\n");
        for (int i = 0; i < Math.min(missingPaths.size(), maxPerCategory); i++)
          sb.append("  ").append(missingPaths.get(i)).append("\n");
        if (missingPaths.size() > maxPerCategory)
          sb.append(String.format("  ... and %d more%n", missingPaths.size() - maxPerCategory));
      }
      if (!extraPaths.isEmpty()) {
        sb.append("\n--- Extra in N2 (found but not expected) ---\n");
        for (int i = 0; i < Math.min(extraPaths.size(), maxPerCategory); i++)
          sb.append("  ").append(extraPaths.get(i)).append("\n");
        if (extraPaths.size() > maxPerCategory)
          sb.append(String.format("  ... and %d more%n", extraPaths.size() - maxPerCategory));
      }
      if (!valueMismatches.isEmpty()) {
        sb.append("\n--- Value mismatches ---\n");
        for (int i = 0; i < Math.min(valueMismatches.size(), maxPerCategory); i++)
          sb.append("  ").append(valueMismatches.get(i)).append("\n");
        if (valueMismatches.size() > maxPerCategory)
          sb.append(String.format("  ... and %d more%n", valueMismatches.size() - maxPerCategory));
      }
      return sb.toString();
    }
  }

  /**
   * Verify the N2 data for a single version against freshly-scanned data.
   * <p>
   * Loads the entire version tree from N2 in one decode pass, then compares
   * the two JObject trees entirely in memory.
   *
   * @param wrapper     the N2Wrapper pointing at the reflectionData.n2 file
   * @param version     the version string (e.g. "1.21.8-fabric")
   * @param scannedData the freshly scanned JObject for this version
   * @return the verification result
   */
  public static VerificationResult verify(N2Wrapper wrapper, String version, JObject scannedData) {
    VerificationResult result = new VerificationResult();

    // Check that the version exists in the N2 file
    List<Value> versionPath = List.of(new JString(version));
    if (!wrapper.exists(versionPath)) {
      result.missingPaths.add(version + " (entire version missing from N2)");
      return result;
    }

    // Load the entire version tree from N2 in ONE decode pass
    Value storedRaw = wrapper.get(versionPath);
    if (!(storedRaw instanceof JObject storedData)) {
      result.valueMismatches.add(version + ": N2 stored type is " + storedRaw.getType() + ", expected OBJECT");
      return result;
    }

    // Now compare entirely in memory
    compareTopLevel(storedData, scannedData, version, result);

    // Also verify path-based decoder operations (getKeys, getType, exists)
    // against the bulk-decoded data to catch navigational decoder bugs
    verifyPathOps(wrapper, storedData, version, result);

    return result;
  }

  /**
   * Verify that path-based decoder operations (getKeys, getType, exists) return
   * correct results by comparing against the bulk-decoded in-memory tree.
   * <p>
   * This catches bugs where the decoder's incremental navigation (which advances
   * the offset through the binary file) produces different results than a single
   * bulk decode. The thread-safety race condition was one such bug.
   * <p>
   * Tests a representative sample of paths: the version root, each top-level
   * package, and the first class entry found under each package.
   */
  private static void verifyPathOps(N2Wrapper wrapper, JObject storedData, String version,
                                    VerificationResult result) {
    List<Value> versionPath = List.of(new JString(version));

    // 1. Verify getType at version root
    Type versionType = wrapper.getType(versionPath);
    if (!versionType.equals(Type.OBJECT)) {
      result.valueMismatches.add(version + " [pathOps]: getType returned " + versionType + ", expected OBJECT");
    }

    // 2. Verify getKeys at version root matches the bulk-decoded keys
    JArray storedKeys = wrapper.getKeys(versionPath);
    Set<String> expectedKeySet = getKeyStrings(storedData);
    Set<String> pathKeySet = new HashSet<>();
    for (Value k : storedKeys.values) {
      if (k instanceof JString s) pathKeySet.add(s.value);
    }
    if (!expectedKeySet.equals(pathKeySet)) {
      result.valueMismatches.add(version + " [pathOps]: getKeys mismatch at version root. " +
          "Expected " + expectedKeySet.size() + " keys, got " + pathKeySet.size());
    }

    // 3. For each top-level key, verify getType, exists, and getKeys one level deeper
    for (Value keyVal : storedData.sortedKeys()) {
      String key = ((JString) keyVal).value;
      List<Value> keyPath = List.of(new JString(version), new JString(key));

      // exists should be true
      if (!wrapper.exists(keyPath)) {
        result.valueMismatches.add(version + "." + key + " [pathOps]: exists returned false");
        continue;
      }

      // getType
      Value childVal = storedData.get(key);
      Type expectedType = childVal.getType();
      Type actualType = wrapper.getType(keyPath);
      if (!expectedType.equals(actualType)) {
        result.valueMismatches.add(version + "." + key + " [pathOps]: getType returned " + actualType + ", expected " + expectedType);
      }

      // getKeys for child objects
      if (childVal instanceof JObject childObj) {
        JArray childKeys = wrapper.getKeys(keyPath);
        Set<String> expectedChildKeys = getKeyStrings(childObj);
        Set<String> actualChildKeys = new HashSet<>();
        for (Value k : childKeys.values) {
          if (k instanceof JString s) actualChildKeys.add(s.value);
        }
        if (!expectedChildKeys.equals(actualChildKeys)) {
          result.valueMismatches.add(version + "." + key + " [pathOps]: getKeys mismatch. " +
              "Expected " + expectedChildKeys.size() + " keys, got " + actualChildKeys.size());
        }

        // 4. Test one class entry under this package (go deeper to find a leaf)
        verifyFirstClassPathOps(wrapper, childObj, version, key, result);
      }
    }

    // 5. Verify exists returns false for a non-existent key
    List<Value> fakePath = List.of(new JString(version), new JString("__nonexistent_package_xyz__"));
    if (wrapper.exists(fakePath)) {
      result.valueMismatches.add(version + " [pathOps]: exists returned true for non-existent key");
    }

    result.pathOpsChecked = true;
  }

  /**
   * Walk into a package subtree to find the first class entry and verify
   * path-based operations on it.
   */
  private static void verifyFirstClassPathOps(N2Wrapper wrapper, JObject packageObj,
                                              String version, String packagePath,
                                              VerificationResult result) {
    for (Value keyVal : packageObj.sortedKeys()) {
      String key = ((JString) keyVal).value;
      Value child = packageObj.get(key);
      if (child instanceof JObject childObj) {
        Set<String> childKeys = getKeyStrings(childObj);
        if (isClassEntry(childKeys)) {
          // Found a class — verify path ops on it
          List<Value> classPath = List.of(new JString(version), new JString(packagePath), new JString(key));
          Type classType = wrapper.getType(classPath);
          if (!classType.equals(Type.OBJECT)) {
            result.valueMismatches.add(version + "." + packagePath + "." + key +
                " [pathOps]: getType returned " + classType + ", expected OBJECT");
          }
          JArray classKeys = wrapper.getKeys(classPath);
          Set<String> actualClassKeys = new HashSet<>();
          for (Value k : classKeys.values) {
            if (k instanceof JString s) actualClassKeys.add(s.value);
          }
          if (!CLASS_KEYS.equals(actualClassKeys)) {
            result.valueMismatches.add(version + "." + packagePath + "." + key +
                " [pathOps]: getKeys mismatch. Expected " + CLASS_KEYS + ", got " + actualClassKeys);
          }
          return; // Only test the first class per package
        } else {
          // Recurse deeper (sub-package)
          verifyFirstClassPathOps(wrapper, childObj, version, packagePath + "." + key, result);
          return; // Only test first branch
        }
      }
    }
  }

  /**
   * Compare top-level keys (packages) between stored and expected trees.
   */
  private static void compareTopLevel(JObject stored, JObject expected, String version,
                                      VerificationResult result) {
    Set<String> storedKeySet = getKeyStrings(stored);
    Set<String> expectedKeySet = getKeyStrings(expected);

    for (String key : expectedKeySet) {
      if (!storedKeySet.contains(key)) {
        result.missingPaths.add(version + "." + key + " (missing top-level key)");
      }
    }
    for (String key : storedKeySet) {
      if (!expectedKeySet.contains(key)) {
        result.extraPaths.add(version + "." + key + " (extra top-level key)");
      }
    }

    for (String key : expectedKeySet) {
      if (storedKeySet.contains(key)) {
        Value expectedVal = expected.get(key);
        Value storedVal = stored.get(key);
        compareTree(storedVal, expectedVal, version + "." + key, result);
      }
    }
  }

  /**
   * Recursively compare a subtree between stored and expected JObject trees.
   */
  private static void compareTree(Value storedValue, Value expectedValue, String displayPath,
                                  VerificationResult result) {
    if (!(expectedValue instanceof JObject expectedObj)) {
      // Leaf value — shouldn't happen at package level but handle gracefully
      return;
    }

    Set<String> expectedKeys = getKeyStrings(expectedObj);

    if (isClassEntry(expectedKeys)) {
      // This is a class — do a deep comparison
      compareClass(storedValue, expectedObj, displayPath, result);
      return;
    }

    // This is a package node — recurse into children
    if (!(storedValue instanceof JObject storedObj)) {
      result.missingPaths.add(displayPath + " (stored is " + storedValue.getType() + ", expected package OBJECT)");
      countClasses(expectedObj, displayPath, result, true);
      return;
    }

    Set<String> storedKeySet = getKeyStrings(storedObj);

    for (String key : expectedKeys) {
      if (!storedKeySet.contains(key)) {
        Value child = expectedObj.get(key);
        if (child instanceof JObject childObj && isClassEntry(getKeyStrings(childObj))) {
          result.missingPaths.add(displayPath + "." + key);
          result.classesChecked++;
        } else {
          result.missingPaths.add(displayPath + "." + key + " (missing subtree)");
          if (child instanceof JObject childObj2) {
            countClasses(childObj2, displayPath + "." + key, result, true);
          }
        }
      }
    }

    for (String key : storedKeySet) {
      if (!expectedKeys.contains(key)) {
        result.extraPaths.add(displayPath + "." + key);
      }
    }

    for (String key : expectedKeys) {
      if (storedKeySet.contains(key)) {
        Value expectedChild = expectedObj.get(key);
        Value storedChild = storedObj.get(key);
        compareTree(storedChild, expectedChild, displayPath + "." + key, result);
      }
    }
  }

  /**
   * Compare a single class entry between stored and expected JObject trees.
   */
  private static void compareClass(Value storedValue, JObject expectedObj, String displayPath,
                                   VerificationResult result) {
    result.classesChecked++;

    if (!(storedValue instanceof JObject storedObj)) {
      result.valueMismatches.add(displayPath + ": stored type is " + storedValue.getType() + ", expected OBJECT");
      return;
    }

    Set<String> storedKeySet = getKeyStrings(storedObj);
    if (!isClassEntry(storedKeySet)) {
      result.valueMismatches.add(displayPath + ": stored keys " + storedKeySet + " don't match class schema " + CLASS_KEYS);
      return;
    }

    boolean matched = true;

    // Compare primitive fields
    for (String key : List.of("name", "superClass", "signature", "sourceFile", "access",
      "isInterface", "isAbstract", "isEnum", "isAnnotation")) {
      matched &= comparePrimitive(storedObj, expectedObj, displayPath, key, result);
    }

    // Compare array fields (interfaces, annotations)
    for (String key : List.of("interfaces", "annotations")) {
      matched &= compareStringArray(storedObj, expectedObj, displayPath, key, result);
    }

    // Compare metadata arrays
    matched &= compareMetadataArray(storedObj, expectedObj, displayPath, "methods", "name", result);
    matched &= compareMetadataArray(storedObj, expectedObj, displayPath, "fields", "name", result);
    matched &= compareMetadataArray(storedObj, expectedObj, displayPath, "innerClasses", "name", result);

    if (matched) result.classesMatched++;
  }

  /**
   * Compare a primitive value (string, number, boolean, null) at a specific key.
   */
  private static boolean comparePrimitive(JObject stored, JObject expected, String displayPath,
                                          String key, VerificationResult result) {
    Value expectedVal = expected.get(key);
    Value storedVal = stored.get(key);

    if (expectedVal == null && storedVal == null) return true;
    if (expectedVal == null) {
      result.valueMismatches.add(displayPath + "." + key + ": expected null key but stored has " + truncate(storedVal.toString(), 80));
      return false;
    }
    if (storedVal == null) {
      result.valueMismatches.add(displayPath + "." + key + ": stored is missing, expected " + truncate(expectedVal.toString(), 80));
      return false;
    }

    String expectedStr = expectedVal.toString();
    String storedStr = storedVal.toString();

    if (!expectedStr.equals(storedStr)) {
      result.valueMismatches.add(displayPath + "." + key + ": expected " + truncate(expectedStr, 80) + " but got " + truncate(storedStr, 80));
      return false;
    }
    return true;
  }

  /**
   * Compare a string array (like interfaces, annotations).
   */
  private static boolean compareStringArray(JObject stored, JObject expected, String displayPath,
                                            String key, VerificationResult result) {
    Value expectedRaw = expected.get(key);
    Value storedRaw = stored.get(key);

    if (!(expectedRaw instanceof JArray expectedArr)) {
      result.valueMismatches.add(displayPath + "." + key + ": expected data is not JArray");
      return false;
    }
    if (!(storedRaw instanceof JArray storedArr)) {
      result.valueMismatches.add(displayPath + "." + key + ": stored type is " +
        (storedRaw == null ? "null" : storedRaw.getClass().getSimpleName()) + ", expected JArray");
      return false;
    }

    if (expectedArr.values.size() != storedArr.values.size()) {
      result.valueMismatches.add(displayPath + "." + key + ": expected " + expectedArr.values.size() +
        " items but got " + storedArr.values.size());
      return false;
    }

    boolean match = true;
    for (int i = 0; i < expectedArr.values.size(); i++) {
      String expectedItem = expectedArr.values.get(i).toString();
      String storedItem = storedArr.values.get(i).toString();
      if (!expectedItem.equals(storedItem)) {
        result.valueMismatches.add(displayPath + "." + key + "[" + i + "]: expected " +
          truncate(expectedItem, 60) + " but got " + truncate(storedItem, 60));
        match = false;
      }
    }
    return match;
  }

  /**
   * Compare a metadata array (methods, fields, innerClasses) by count and identity key.
   */
  private static boolean compareMetadataArray(JObject stored, JObject expected, String displayPath,
                                              String arrayKey, String identityKey,
                                              VerificationResult result) {
    Value expectedRaw = expected.get(arrayKey);
    Value storedRaw = stored.get(arrayKey);

    if (!(expectedRaw instanceof JArray expectedArr)) {
      result.valueMismatches.add(displayPath + "." + arrayKey + ": expected data is not JArray");
      return false;
    }
    if (!(storedRaw instanceof JArray storedArr)) {
      result.valueMismatches.add(displayPath + "." + arrayKey + ": stored type is " +
        (storedRaw == null ? "null" : storedRaw.getClass().getSimpleName()) + ", expected JArray");
      return false;
    }

    if (expectedArr.values.size() != storedArr.values.size()) {
      result.valueMismatches.add(displayPath + "." + arrayKey + ": expected " + expectedArr.values.size() +
        " entries but got " + storedArr.values.size());
      // Continue to check which ones are missing/extra
    }

    Map<String, List<Value>> expectedByName = groupByIdentity(expectedArr, identityKey);
    Map<String, List<Value>> storedByName = groupByIdentity(storedArr, identityKey);

    boolean match = expectedArr.values.size() == storedArr.values.size();

    for (String name : expectedByName.keySet()) {
      int expectedCount = expectedByName.get(name).size();
      int storedCount = storedByName.getOrDefault(name, List.of()).size();
      if (storedCount == 0) {
        result.valueMismatches.add(displayPath + "." + arrayKey + ": missing entry '" + name + "' (expected " + expectedCount + ")");
        match = false;
      } else if (expectedCount != storedCount) {
        result.valueMismatches.add(displayPath + "." + arrayKey + ": entry '" + name + "' count mismatch: expected " + expectedCount + " but got " + storedCount);
        match = false;
      }
    }

    for (String name : storedByName.keySet()) {
      if (!expectedByName.containsKey(name)) {
        result.valueMismatches.add(displayPath + "." + arrayKey + ": extra entry '" + name + "' (" + storedByName.get(name).size() + " occurrences)");
        match = false;
      }
    }

    return match;
  }

  private static Map<String, List<Value>> groupByIdentity(JArray array, String identityKey) {
    Map<String, List<Value>> map = new LinkedHashMap<>();
    for (Value v : array.values) {
      if (v instanceof JObject obj) {
        Value idVal = obj.get(identityKey);
        String id = idVal != null ? idVal.toPlainString() : "<null>";
        map.computeIfAbsent(id, k -> new ArrayList<>()).add(v);
      }
    }
    return map;
  }

  private static boolean isClassEntry(Set<String> keys) {
    return keys.containsAll(CLASS_KEYS) && keys.size() == CLASS_KEYS.size();
  }

  private static Set<String> getKeyStrings(JObject obj) {
    return obj.entries.keySet().stream()
      .map(v -> ((JString) v).value)
      .collect(Collectors.toSet());
  }

  /**
   * Count all class entries under a JObject tree and add them to missingPaths.
   */
  private static void countClasses(JObject obj, String displayPath, VerificationResult result, boolean addToMissing) {
    for (Map.Entry<Value, Value> entry : obj.entries.entrySet()) {
      String key = ((JString) entry.getKey()).value;
      Value value = entry.getValue();
      if (value instanceof JObject childObj) {
        Set<String> childKeys = getKeyStrings(childObj);
        if (isClassEntry(childKeys)) {
          result.classesChecked++;
          if (addToMissing) result.missingPaths.add(displayPath + "." + key);
        } else {
          countClasses(childObj, displayPath + "." + key, result, addToMissing);
        }
      }
    }
  }

  private static String truncate(String s, int max) {
    if (s.length() <= max) return s;
    return s.substring(0, max) + "...";
  }
}
