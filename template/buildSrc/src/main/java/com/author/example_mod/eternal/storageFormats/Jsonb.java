package com.author.example_mod.eternal.storageFormats;

import com.google.gson.Gson;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.UnmodifiableView;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * An extension of JSON
 */
public abstract class Jsonb {
  private static final Gson gson = new Gson();

  public enum Type {
    BINARY,
    NULL,
    BOOLEAN,
    NUMBER,
    STRING,
    ARRAY,
    OBJECT,
    EMPTY
  }

  public abstract static class Value implements Comparable<Value> {
    private String string = null;
    private String prettyString = null;
    private String plainString = null;
    private String contentHashCache = null;

    protected abstract String getString();

    protected abstract String getPrettyString();

    protected abstract String getPlainString();

    @Override
    public String toString() {
      if (string == null)
        string = getString();
      return string;
    }

    public String toPrettyString() {
      if (prettyString == null)
        prettyString = getPrettyString();
      return prettyString;
    }

    public String toPlainString() {
      if (plainString == null)
        plainString = getPlainString();
      return plainString;
    }

    /**
     * Returns a fixed-length hex string (32 chars / 128-bit) content hash.
     * This is much cheaper than toString() for large composite values because
     * it never materializes the full serialized form — it hashes recursively.
     */
    public String contentHash() {
      if (contentHashCache == null)
        contentHashCache = computeContentHash();
      return contentHashCache;
    }

    protected String computeContentHash() {
      // Default: hash the toString() — overridden by composites for efficiency
      return hashString(toString());
    }

    // FNV-1a inspired 128-bit hash split across two longs
    protected static final long FNV_OFFSET_A = 0xcbf29ce484222325L;
    protected static final long FNV_PRIME_A = 0x100000001b3L;
    protected static final long FNV_OFFSET_B = 0x6c62272e07bb0142L;
    protected static final long FNV_PRIME_B = 0x01000193L;

    protected static long[] hashMix(long hashA, long hashB, long value) {
      hashA ^= value;
      hashA *= FNV_PRIME_A;
      hashB ^= Long.reverseBytes(value);
      hashB *= FNV_PRIME_B;
      return new long[]{hashA, hashB};
    }

    protected static String hashToHex(long a, long b) {
      return String.format("%016x%016x", a, b);
    }

    protected static String hashString(String s) {
      byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
      long a = FNV_OFFSET_A;
      long b = FNV_OFFSET_B;
      for (byte byt : bytes) {
        long[] result = hashMix(a, b, byt & 0xffL);
        a = result[0];
        b = result[1];
      }
      return hashToHex(a, b);
    }

    @Override
    public abstract boolean equals(Object o);

    @Override
    public abstract int hashCode();

    public abstract Type getType();

    @Override
    public int compareTo(@NotNull Value other) {
      if (this.equals(other)) return 0;
      int base = getType().compareTo(other.getType());
      if (base != 0) return base;
      return toString().compareTo(other.toString());
    }
  }

  public static Value parse(String value) {
    return parse(value, true);
  }

  public static Value parse(String value, boolean isRoot) {
    if (isRoot)
      value = stripComments(value);

    value = value.trim();
    if (value.equals("null")) return new JNull();
    if (value.equals("true")) return new JBoolean(true);
    if (value.equals("false")) return new JBoolean(false);
    if (value.startsWith("<")) return JBinary.fromWrapped(value);
    if (value.matches("^[0-9eE.+-]+$")) return new JNumber(value);
    if (value.startsWith("\"")) return JString.fromWrapped(value);
    if (value.startsWith("[")) {
      StringBuilder builder = new StringBuilder();
      int bracketDepth = 0;
      int curlyDepth = 0;
      boolean inString = false;
      boolean hasSlash = false;
      List<Value> entries = new ArrayList<>();
      for (String c : value.split(""))
        switch (c) {
          case "[" -> {
            hasSlash = false;
            if (!inString)
              bracketDepth++;
            if (bracketDepth > 1)
              builder.append(c);
          }
          case "{" -> {
            hasSlash = false;
            if (!inString)
              curlyDepth++;
            builder.append(c);
          }
          case "]" -> {
            hasSlash = false;
            if (!inString)
              bracketDepth--;
            if (!inString && bracketDepth == 0 && curlyDepth == 0) {
              if (!builder.toString().isBlank())
                entries.add(parse(builder.toString(), false));
              builder.replace(0, builder.length(), "");
              continue;
            }
            builder.append(c);
          }
          case "}" -> {
            hasSlash = false;
            if (!inString)
              curlyDepth--;
            builder.append(c);
          }
          case "\"" -> {
            if (hasSlash) {
              builder.append(c);
              hasSlash = false;
              continue;
            }
            inString = !inString;
            builder.append(c);
          }
          case "\\" -> {
            if (inString) builder.append(c);
            hasSlash = !hasSlash;
          }
          case "," -> {
            if (!inString && bracketDepth == 1 && curlyDepth == 0) {
              entries.add(parse(builder.toString(), false));
              builder.replace(0, builder.length(), "");
              continue;
            }
            builder.append(c);
          }
          default -> {
            if (inString || !c.isBlank())
              builder.append(c);
          }
        }
      if (bracketDepth > 0) throw new RuntimeException("Failed to parse json value (array), missing closing bracket");
      if (bracketDepth < 0) throw new RuntimeException("Failed to parse json value (array), missing opening bracket");
      if (curlyDepth > 0)
        throw new RuntimeException("Failed to parse json value (array), missing closing curly bracket");
      if (curlyDepth < 0)
        throw new RuntimeException("Failed to parse json value (array), missing opening curly bracket");
      if (inString) throw new RuntimeException("Failed to parse json value (array), missing closing quotation mark");
      if (!builder.isEmpty())
        throw new RuntimeException("Failed to parse json value, unexpected value left after parsing array: " + builder);
      return new JArray(entries);
    }
    if (value.startsWith("{")) {
      StringBuilder builder = new StringBuilder();
      int bracketDepth = 0;
      int curlyDepth = 0;
      boolean inString = false;
      boolean hasSlash = false;
      Value key = null;
      HashMap<Value, Value> entries = new HashMap<>();
      for (String c : value.split(""))
        switch (c) {
          case "[" -> {
            hasSlash = false;
            if (!inString)
              bracketDepth++;
            builder.append(c);
          }
          case "{" -> {
            hasSlash = false;
            if (!inString)
              curlyDepth++;
            if (curlyDepth > 1)
              builder.append(c);
          }
          case "]" -> {
            hasSlash = false;
            if (!inString)
              bracketDepth--;
            builder.append(c);
          }
          case "}" -> {
            hasSlash = false;
            if (!inString)
              curlyDepth--;
            if (!inString && bracketDepth == 0 && curlyDepth == 0) {
              if (key != null)
                entries.put(key, parse(builder.toString(), false));
              key = null;
              builder.replace(0, builder.length(), "");
              continue;
            }
            builder.append(c);
          }
          case "\"" -> {
            if (hasSlash) {
              builder.append(c);
              hasSlash = false;
              continue;
            }
            inString = !inString;
            builder.append(c);
          }
          case "\\" -> {
            if (inString) builder.append(c);
            hasSlash = !hasSlash;
          }
          case ":" -> {
            if (!inString && bracketDepth == 0 && curlyDepth == 1) {
              if (key != null) throw new RuntimeException("Missing value for key");
              key = parse(builder.toString().trim(), false);
              builder.replace(0, builder.length(), "");
              continue;
            }
            builder.append(c);
          }
          case "," -> {
            if (!inString && bracketDepth == 0 && curlyDepth == 1) {
              if (key == null) throw new RuntimeException("Missing key for value");
              entries.put(key, parse(builder.toString(), false));
              key = null;
              builder.replace(0, builder.length(), "");
              continue;
            }
            builder.append(c);
          }
          default -> {
            if (inString || !c.isBlank())
              builder.append(c);
          }
        }
      if (bracketDepth > 0) throw new RuntimeException("Failed to parse json value (object), missing closing bracket");
      if (bracketDepth < 0) throw new RuntimeException("Failed to parse json value (object), missing opening bracket");
      if (curlyDepth > 0)
        throw new RuntimeException("Failed to parse json value (object), missing closing curly bracket");
      if (curlyDepth < 0)
        throw new RuntimeException("Failed to parse json value (object), missing opening curly bracket");
      if (inString) throw new RuntimeException("Failed to parse json value (object), missing closing quotation mark");
      if (!builder.isEmpty())
        throw new RuntimeException("Failed to parse json value, unexpected value left after parsing object: " + builder);
      return new JObject(entries);
    }
    throw new RuntimeException("Cannot parse value to valid json: " + value);
  }

  private static String stripComments(String value) {
    List<String> lines = new ArrayList<>();
    for (String line : value.split("\n")) {
      boolean inString = false;
      boolean hasBackSlash = false;
      boolean hasForwardSlash = false;
      boolean addedLine = false;
      for (int index = 0; index < line.length(); index++) {
        String c = line.substring(index, index + 1);
        switch (c) {
          case "\"" -> {
            if (hasBackSlash)
              hasBackSlash = false;
            else
              inString = !inString;
            hasForwardSlash = false;
          }
          case "\\" -> {
            hasBackSlash = !hasBackSlash;
            hasForwardSlash = false;
          }
          case "/" -> {
            if (!inString && hasForwardSlash) {
              lines.add(line.substring(0, index - 1));
              addedLine = true;
              index = line.length();
            }
            hasForwardSlash = true;
          }
        }
      }
      if (!addedLine)
        lines.add(line);
    }
    return String.join("\n", lines);
  }

  private static String layerLogs(String logs) {
    return Stream.of(logs.split("\n")).map(line -> "  " + line).collect(Collectors.joining("\n"));
  }

  public static class JBinary extends Value {

    public static Value ofNullable(@Nullable byte[] value) {
      if (value == null) return new JNull();
      return new JBinary(value);
    }

    @Override
    public Type getType() {
      return Type.BINARY;
    }

    private static final HexFormat hexFormat = HexFormat.of();

    public JBinary(byte[] value) {
      this.value = value;
    }

    public JBinary(String hex) {

      this.value = hexFormat.parseHex(hex);
    }

    public static JBinary fromWrapped(String value) {
      StringBuilder builder = new StringBuilder();
      for (String c : value.split("")) {
        if (c.isBlank()) continue;
        if (c.equals(">")) continue;
        if (c.equals("<")) continue;
        builder.append(c);
      }
      return new JBinary(builder.toString());
    }

    public final byte[] value;

    @Override
    protected String getString() {
      return "<" + hexFormat.formatHex(value) + ">";
    }

    @Override
    protected String getPrettyString() {
      return getString();
    }

    @Override
    protected String getPlainString() {
      return "\"<" + hexFormat.formatHex(value) + ">\"";
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof JBinary otherB && Arrays.equals(otherB.value, value);
    }

    @Override
    public int hashCode() {
      return Arrays.hashCode(value);
    }
  }

  public static class JNull extends Value {
    public JNull() {
    }

    @Override
    public Type getType() {
      return Type.NULL;
    }

    @Override
    protected String getString() {
      return "null";
    }

    @Override
    protected String getPrettyString() {
      return getString();
    }

    @Override
    protected String getPlainString() {
      return getString();
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof JNull;
    }

    @Override
    public int hashCode() {
      return NullPointerException.class.hashCode();
    }
  }

  public static class JNumber extends Value {
    public static Value ofNullable(@Nullable String value) {
      if (value == null) return new JNull();
      return new JNumber(value);
    }

    public enum Type {
      Integer(Integer.class),
      Float(Float.class),
      Long(Long.class),
      Double(Double.class);
      public final Class<? extends Number> clazz;

      Type(Class<? extends Number> clazz) {
        this.clazz = clazz;
      }
    }

    @Override
    public Jsonb.Type getType() {
      return Jsonb.Type.NUMBER;
    }

    public JNumber(int value) {
      this.value = String.valueOf(value);
      this.type = Type.Integer;
    }

    public JNumber(float value) {
      this.value = String.valueOf(value);
      this.type = Type.Float;
    }

    public JNumber(long value) {
      this.value = String.valueOf(value);
      this.type = Type.Long;
    }

    public JNumber(double value) {
      this.value = String.valueOf(value);
      this.type = Type.Double;
    }

    public JNumber(String value) {
      if (value == null) throw new RuntimeException("Value cannot be null");
      JNumber temp = new JNumber(value, true);
      this.value = String.valueOf(temp.getAuto());
      this.type = temp.getAutoNumberType();
    }

    private JNumber(String value, boolean ignored) {
      this.value = value;
      this.type = null;
    }

    public final Type type;
    public final String value;

    public int getInt() {
      try {
        return Integer.parseInt(value);
      } catch (NumberFormatException e) {
        double doubleVal = Double.parseDouble(value);
        if (doubleVal == (int) doubleVal) {
          return (int) doubleVal;
        }
        throw e;
      }
    }

    public float getFloat() {
      double doubleVal = Double.parseDouble(value);
      float val = Float.parseFloat(value);
      if (doubleVal != val) throw new NumberFormatException("Too small");
      if (Double.isInfinite(val)) throw new NumberFormatException("Infinite");
      return val;
    }

    public long getLong() {
      return Long.parseLong(value);
    }

    public double getDouble() {
      double val = Double.parseDouble(value);
      if (Double.isInfinite(val)) throw new NumberFormatException("Infinite");
      return val;
    }

    public Type getNumberType() {
      return type;
    }

    public Type getAutoNumberType() {
      if (type != null) return type;
      return Type.valueOf(getAuto().getClass().getSimpleName());
    }

    public Number getAuto() {
      if (type != null) {
        if (type.equals(Type.Integer))
          return getInt();
        if (type.equals(Type.Float))
          return getFloat();
        if (type.equals(Type.Long))
          return getLong();
        if (type.equals(Type.Double))
          return getDouble();
      }
      try {
        return getInt();
      } catch (NumberFormatException ignored) {
      }
      try {
        float val = getFloat();
        if (val == (int) val) return (int) val;
        if (val == (long) val) return (long) val;
        return val;
      } catch (NumberFormatException ignored) {
      }
      try {
        return getLong();
      } catch (NumberFormatException ignored) {
      }
      try {
        double val = getDouble();
        if (val == (int) val) return (int) val;
        if (val == (long) val) return (long) val;
        return val;
      } catch (NumberFormatException ignored) {
      }
      throw new NumberFormatException("Failed to cast " + value + " to any known number type");
    }

    @Override
    protected String getString() {
      return value;
    }

    @Override
    protected String getPrettyString() {
      return getString();
    }

    @Override
    protected String getPlainString() {
      return getString();
    }

    @Override
    public boolean equals(Object o) {
      if (o == null || getClass() != o.getClass()) return false;
      JNumber jNumber = (JNumber) o;
      return Objects.equals(value, jNumber.value);
    }

    @Override
    public int hashCode() {
      return Objects.hash(value);
    }
  }

  public static class JBoolean extends Value {
    @Override
    public Type getType() {
      return Type.BOOLEAN;
    }

    public JBoolean(boolean value) {
      this.value = value;
    }

    public final boolean value;

    @Override
    protected String getString() {
      return value ? "true" : "false";
    }

    @Override
    protected String getPrettyString() {
      return getString();
    }

    @Override
    protected String getPlainString() {
      return getString();
    }

    @Override
    public boolean equals(Object o) {
      if (o == null || getClass() != o.getClass()) return false;
      JBoolean jBoolean = (JBoolean) o;
      return value == jBoolean.value;
    }

    @Override
    public int hashCode() {
      return Objects.hashCode(value);
    }
  }

  public static class JString extends Value {
    public static Value ofNullable(@Nullable String value) {
      if (value == null) return new JNull();
      return new JString(value);
    }

    @Override
    public Type getType() {
      return Type.STRING;
    }

    public JString(String value) {
      if (value == null) throw new RuntimeException("Value cannot be null");
      this.value = value;
    }

    public static JString fromWrapped(String wrappedValue) {
      return new JString(gson.fromJson(wrappedValue, String.class));
    }

    public final String value;

    @Override
    protected String getString() {
      return gson.toJson(value);
    }

    @Override
    protected String getPrettyString() {
      return getString();
    }

    @Override
    protected String getPlainString() {
      return getString();
    }

    @Override
    public boolean equals(Object o) {
      if (o == null || getClass() != o.getClass()) return false;
      JString jString = (JString) o;
      return Objects.equals(value, jString.value);
    }

    @Override
    public int hashCode() {
      return Objects.hashCode(value);
    }
  }

  public static class JArray extends Value {
    @Override
    public Type getType() {
      return Type.ARRAY;
    }

    public JArray(Value[] values) {
      this.values = List.of(values);
    }

    public JArray(List<Value> values) {
      this(values.toArray(new Value[0]));
    }

    @UnmodifiableView
    public final List<Value> values;

    @Override
    protected String getString() {
      return "["
        + values.stream().map(Value::toString).collect(Collectors.joining(","))
        + "]";
    }

    @Override
    protected String getPrettyString() {
      return values.isEmpty() ?
        "[]" :
        "[\n" + layerLogs(values.stream().map(Value::toPrettyString).collect(Collectors.joining(",\n"))) + "\n]";
    }

    @Override
    protected String getPlainString() {
      return "["
        + values.stream().map(Value::toPlainString).collect(Collectors.joining(","))
        + "]";
    }

    @Override
    protected String computeContentHash() {
      long a = FNV_OFFSET_A ^ 0xAA; // Tag for ARRAY type
      long b = FNV_OFFSET_B ^ 0xAA;
      long[] mix = hashMix(a, b, values.size());
      a = mix[0]; b = mix[1];
      for (Value v : values) {
        // Hash the child's content hash string to mix it in
        String childHash = v.contentHash();
        for (int i = 0; i < childHash.length(); i++) {
          mix = hashMix(a, b, childHash.charAt(i));
          a = mix[0]; b = mix[1];
        }
      }
      return hashToHex(a, b);
    }

    @Override
    public boolean equals(Object o) {
      if (o == null || getClass() != o.getClass()) return false;
      JArray jArray = (JArray) o;
      return Objects.equals(values, jArray.values);
    }

    @Override
    public int hashCode() {
      return Objects.hashCode(values);
    }
  }

  /**
   * Is actually just a map from value to value, instead of string to value.
   */
  public static class JObject extends Value {
    @Override
    public Type getType() {
      return Type.OBJECT;
    }

    public JObject(Map<Value, Value> entries) {
      this.entries = Collections.unmodifiableMap(entries);
    }

    @UnmodifiableView
    public final Map<Value, Value> entries;

    public Value get(String key) {
      return entries.get(new JString(key));
    }

    public Value get(Value key) {
      return entries.get(key);
    }

    public <T extends Value> T get(String key, Class<T> type) {
      Value value = entries.get(new JString(key));
      return type.cast(value);
    }

    public <T extends Value> T get(Value key, Class<T> type) {
      Value value = entries.get(key);
      return type.cast(value);
    }

    public boolean containsKey(Value key) {
      return entries.containsKey(key);
    }

    public List<Map.Entry<Value, Value>> sortedEntries() {
      return this.entries.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
    }

    public List<Value> sortedKeys() {
      return this.entries.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(Map.Entry::getKey).toList();
    }

    public List<Value> sortedValues() {
      return this.entries.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(Map.Entry::getValue).toList();
    }

    @Override
    protected String getString() {
      return "{"
        + sortedEntries().stream()
        .map(entry -> entry.getKey().toString() + ":" + entry.getValue().toString())
        .collect(Collectors.joining(","))
        + "}";
    }

    @Override
    protected String getPrettyString() {
      return entries.isEmpty() ?
        "{}" :
        "{\n" + sortedEntries().stream()
          .map(entry -> "  " + entry.getKey().toPrettyString() + ": " + entry.getValue().toPrettyString())
          .collect(Collectors.joining(",\n")) + "\n}";
    }

    @Override
    protected String getPlainString() {
      return "{"
        + sortedEntries().stream()
        .map(entry -> entry.getKey().toPlainString() + ":" + entry.getValue().toPlainString())
        .collect(Collectors.joining(","))
        + "}";
    }

    @Override
    protected String computeContentHash() {
      long a = FNV_OFFSET_A ^ 0xBB; // Tag for OBJECT type
      long b = FNV_OFFSET_B ^ 0xBB;
      long[] mix = hashMix(a, b, entries.size());
      a = mix[0]; b = mix[1];
      for (Map.Entry<Value, Value> entry : sortedEntries()) {
        String keyHash = entry.getKey().contentHash();
        for (int i = 0; i < keyHash.length(); i++) {
          mix = hashMix(a, b, keyHash.charAt(i));
          a = mix[0]; b = mix[1];
        }
        String valHash = entry.getValue().contentHash();
        for (int i = 0; i < valHash.length(); i++) {
          mix = hashMix(a, b, valHash.charAt(i));
          a = mix[0]; b = mix[1];
        }
      }
      return hashToHex(a, b);
    }

    @Override
    public boolean equals(Object o) {
      if (o == null || getClass() != o.getClass()) return false;
      JObject jObject = (JObject) o;
      return Objects.equals(entries, jObject.entries);
    }

    @Override
    public int hashCode() {
      return Objects.hashCode(entries);
    }
  }

  static class JEmpty extends Value {
    @Override
    public Type getType() {
      return Type.EMPTY;
    }

    @Override
    public int hashCode() {
      return EmptyStackException.class.hashCode();
    }

    @Override
    protected String getString() {
      return "empty";
    }

    @Override
    protected String getPrettyString() {
      return getString();
    }

    @Override
    protected String getPlainString() {
      return getString();
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof JEmpty;
    }
  }
}
