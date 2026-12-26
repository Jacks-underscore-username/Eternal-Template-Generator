package com.author.example_mod.eternal.storageFormats;

import com.author.example_mod.eternal.storageFormats.Jsonb.*;
import kotlin.Pair;

import javax.annotation.Nonnull;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public abstract class N2 {
  private enum Type {
    NUM, EXT, STR, BIN, LST, MAP, PTR, REF
  }

  public static class Encoder {
    public Encoder() {
      this(true);
    }

    public Encoder(boolean debug) {
      this(debug, true);
    }

    public Encoder(boolean debug, boolean useTempFiles) {
      this.debug = debug;
      this.seen = new HashMap<>();
      this.costs = new HashMap<>();
      this.schemaCounts = new HashMap<>();
      if (useTempFiles) {
        try {
          File tmpFile = File.createTempFile("n2-encoder-parts", ".bin");
          tmpFile.deleteOnExit();
          this.partsFile = new RandomAccessFile(tmpFile, "rw");
        } catch (IOException e) {
          throw new RuntimeException("Failed to create temp file for encoder parts: " + e.getMessage());
        }
      } else {
        this.partsFile = null;
      }
    }

    private final boolean debug;

    private static final Pattern stringSplitter = Pattern.compile("[^a-zA-Z0-9]*[a-zA-Z0-9 _-]*");

    // When partsFile is null, we use the in-memory partsList fallback.
    private final RandomAccessFile partsFile;
    private final ArrayList<byte[]> partsList = new ArrayList<>();
    private long currentSize = 0;
    // Map from value content hash to byte offset it was written at.
    private final HashMap<String, Long> seen;
    // Map from value content hash to estimated cost of encoding it.
    private final HashMap<String, Long> costs;
    private final HashMap<String, Long> schemaCounts;

    private Jsonb.Type lastType = null;
    private boolean isFirst = true;
    private long lastEnd = 0;

    public void encode(Value value) {
      encode(value, false);
    }

    public void encode(Value value, boolean alreadyCounted) {
      if (!isFirst && !(value.getType().equals(Jsonb.Type.ARRAY) || value.getType().equals(Jsonb.Type.OBJECT)))
        throw new RuntimeException("Cannot append to a non array / object.");
      if (lastType != null && !value.getType().equals(lastType))
        throw new RuntimeException("Cannot append a value of type " + value.getType() + " to a value of type " + lastType);

      if (!alreadyCounted)
        countSchema(value);
      encodeAny(value, false, true);

      lastType = value.getType();
      isFirst = false;
      lastEnd = currentSize;

    }

    private long flushedSize = 0;

    private void writePart(byte[] part) {
      if (partsFile != null) {
        try {
          partsFile.seek(currentSize);
          partsFile.write(part);
        } catch (IOException e) {
          throw new RuntimeException("Failed to write encoder part to temp file: " + e.getMessage());
        }
      } else {
        partsList.add(part);
      }
      this.currentSize = currentSize + part.length;
    }

    public byte[] flush() {
      int length = Math.toIntExact(currentSize - flushedSize);
      byte[] result = new byte[length];
      if (partsFile != null) {
        try {
          partsFile.seek(flushedSize);
          partsFile.readFully(result);
        } catch (IOException e) {
          throw new RuntimeException("Failed to read encoder parts from temp file: " + e.getMessage());
        }
      } else {
        int offset = 0;
        for (byte[] part : partsList) {
          System.arraycopy(part, 0, result, offset, part.length);
          offset += part.length;
        }
        partsList.clear();
      }
      flushedSize = currentSize;
      return result;
    }

    public void countSchema(Value value) {
      if (value instanceof JObject obj) {
        String key = schemaKeyHash(obj);
        schemaCounts.put(key, schemaCounts.getOrDefault(key, 0L) + 1);
        for (Value item : obj.sortedValues())
          countSchema(item);
      }
      if (value instanceof JArray arr) for (Value item : arr.values)
        countSchema(item);
    }

    private String schemaKeyHash(JObject obj) {
      List<Value> keys = obj.sortedKeys();
      long a = Jsonb.Value.FNV_OFFSET_A ^ 0xCC;
      long b = Jsonb.Value.FNV_OFFSET_B ^ 0xCC;
      long[] mix = Jsonb.Value.hashMix(a, b, keys.size());
      a = mix[0]; b = mix[1];
      for (Value k : keys) {
        String kh = k.contentHash();
        for (int i = 0; i < kh.length(); i++) {
          mix = Jsonb.Value.hashMix(a, b, kh.charAt(i));
          a = mix[0]; b = mix[1];
        }
      }
      return Jsonb.Value.hashToHex(a, b);
    }

    private void writeUnsignedVarInt(Type type, long value) {
      if (value < 0) throw new RuntimeException("Value is not a positive integer: " + value);
      byte[] part;
      if (value < 28) {
        part = new byte[1];
        part[0] = (byte) (type.ordinal() << 5 | value);
      } else if (value < 0x100) {
        part = new byte[2];
        part[0] = (byte) value;
        part[1] = (byte) (type.ordinal() << 5 | 0x1c);

        if (debug) {
          long newValue = ByteBuffer.wrap(new byte[]{part[0], 0}).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xff;
          if (newValue != value)
            throw new RuntimeException("Expected " + value + " but got " + newValue);
        }
      } else if (value < 0x10000) {
        part = new byte[3];
        ByteBuffer buffer = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) value);
        System.arraycopy(buffer.array(), 0, part, 0, 2);
        part[2] = (byte) (type.ordinal() << 5 | 0x1d);

        if (debug) {
          byte[] arr = new byte[2];
          System.arraycopy(part, 0, arr, 0, 2);
          long newValue = ByteBuffer.wrap(arr).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff;
          if (newValue != value)
            throw new RuntimeException("Expected " + value + " but got " + newValue);
        }
      } else if (value < 0x100000000L) {
        part = new byte[5];
        ByteBuffer buffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt((int) value);
        System.arraycopy(buffer.array(), 0, part, 0, 4);
        part[4] = (byte) (type.ordinal() << 5 | 0x1e);

        if (debug) {
          byte[] arr = new byte[4];
          System.arraycopy(part, 0, arr, 0, 4);
          long newValue = ByteBuffer.wrap(arr).order(ByteOrder.LITTLE_ENDIAN).getInt();
          if (newValue != value)
            throw new RuntimeException("Expected " + value + " but got " + newValue);
        }
      } else {
        part = new byte[9];
        ByteBuffer buffer = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putLong(value);
        System.arraycopy(buffer.array(), 0, part, 0, 8);
        part[8] = (byte) (type.ordinal() << 5 | 0x1f);

        if (debug) {
          byte[] arr = new byte[8];
          System.arraycopy(part, 0, arr, 0, 8);
          long newValue = ByteBuffer.wrap(arr).order(ByteOrder.LITTLE_ENDIAN).getLong();
          if (newValue != value)
            throw new RuntimeException("Expected " + value + " but got " + newValue);
        }
      }
      writePart(part);
    }

    private void writeSignedVarInt(Type type, long value) {
      byte[] part;
      if (value >= -14 && value < 14) {
        // Zigzag encode small values in single byte.
        long zigzag = value << 1 ^ value >> 63;
        part = new byte[1];
        part[0] = (byte) (type.ordinal() << 5 | zigzag);
      } else if (value >= -0x80 && value < 0x80) {
        part = new byte[2];
        part[0] = (byte) (value & 0xff);
        part[1] = (byte) (type.ordinal() << 5 | 0x1c);
      } else if (value >= -0x8000 && value < 0x8000) {
        part = new byte[3];
        ByteBuffer buffer = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) value);
        System.arraycopy(buffer.array(), 0, part, 0, 2);
        part[2] = (byte) (type.ordinal() << 5 | 0x1d);
      } else if (value >= -0x80000000L && value < 0x80000000L) {
        part = new byte[5];
        ByteBuffer buffer = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt((int) value);
        System.arraycopy(buffer.array(), 0, part, 0, 4);
        part[4] = (byte) (type.ordinal() << 5 | 0x1e);
      } else {
        part = new byte[9];
        ByteBuffer buffer = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putLong(value);
        System.arraycopy(buffer.array(), 0, part, 0, 8);
        part[8] = (byte) (type.ordinal() << 5 | 0x1f);
      }
      writePart(part);
    }

    private void encodeAny(String value) {
      encodeAny(new JString(value));
    }

    private void encodeAny(Value value) {
      encodeAny(value, false);
    }

    private long encodeAny(Value value, boolean skipPointer) {
      return encodeAny(value, skipPointer, false);
    }

    private long encodeAny(Value value, boolean skipPointer, boolean isTopLevel) {
      String hash = value.contentHash();
      long seenOffset = seen.getOrDefault(hash, 0L);
      if (seenOffset > 0 && !isTopLevel) {
        long estimatedCost = costs.getOrDefault(hash, (long) Integer.MAX_VALUE);
        long delta = currentSize - seenOffset;
        long estimatedPtrCost = delta < 28 ? 1 : delta < 0x100 ? 2 : delta < 0x10000 ? 3 : delta < 0x100000000L ? 5 : 9;
        if (estimatedCost > estimatedPtrCost) {
          if (skipPointer) return seenOffset;
          return encodePtr(seenOffset);
        }
      }

      long start = currentSize;
      switch (value) {
        case JNull ignored -> encodeRef(0);
        case JBoolean bool when bool.value -> encodeRef(1);
        case JBoolean ignored -> encodeRef(2);
        case JNumber num -> encodeNum(num);
        case JString str -> encodeStr(str);
        case JArray arr -> encodeList(arr, isTopLevel);
        case JObject obj -> encodeMap(obj, isTopLevel);
        case JBinary bin -> encodeBin(bin);
        default -> throw new RuntimeException("Unsupported value: " + value);
      }
      seen.put(hash, currentSize);
      costs.put(hash, currentSize - start);
      return currentSize;
    }

    private void encodeRef(int index) {
      writeUnsignedVarInt(Type.REF, index);
    }

    private long encodePtr(long offset) {
      writeUnsignedVarInt(Type.PTR, currentSize - offset);
      return offset;
    }

    private void encodeNum(JNumber num) {
      long[] split = splitNumber(num);
      long base = split[0];
      long power = split[1];
      long longValue = num.getAuto().longValue();
      if (power < 0) {
        encodeDecimal(base, power);
        return;
      }
      int floatCost = signedVarIntSize(base) + signedVarIntSize(power);
      int intCost = signedVarIntSize(longValue);
      if (floatCost < intCost) encodeDecimal(base, power);
      else encodeInteger(longValue);
    }

    private void encodeDecimal(long base, long power) {
      writeSignedVarInt(Type.NUM, base);
      writeSignedVarInt(Type.EXT, power);
    }

    private void encodeInteger(long num) {
      writeSignedVarInt(Type.NUM, num);
    }

    private int signedVarIntSize(long value) {
      if (value >= -14 && value < 14) return 1;
      if (value >= -0x80 && value < 0x80) return 2;
      if (value >= -0x8000 && value < 0x8000) return 3;
      if (value >= -0x80000000L && value < 0x80000000L) return 5;
      return 9;
    }

    private List<String> splitStr(String str) {
      Matcher matcher = stringSplitter.matcher(str);
      List<String> result = new ArrayList<>();
      while (matcher.find()) {
        String group = matcher.group();
        if (!group.isEmpty()) result.add(group);
      }
      return result;
    }

    private void encodeStr(JString str) {
      if (str.value.length() >= 28) {
        // Attempt to split longer strings to look for reuse
        List<String> parts = splitStr(str.value);
        if (parts.size() > 1) {
          long start = currentSize;
          for (int index = parts.size() - 1; index >= 0; index--)
            encodeAny(parts.get(index));
          writeUnsignedVarInt(Type.STR, currentSize - start);
          writeUnsignedVarInt(Type.EXT, parts.size());
          return;
        }
      }
      byte[] utf8 = str.value.getBytes(StandardCharsets.UTF_8);
      writePart(utf8);
      writeUnsignedVarInt(Type.STR, utf8.length);
    }

    private void encodeBin(JBinary bin) {
      writePart(bin.value);
      writeUnsignedVarInt(Type.BIN, bin.value.length);
    }

    private void writeList(JArray list) {
      for (int index = list.values.size() - 1; index >= 0; index--)
        encodeAny(list.values.get(index));
    }

    private void encodeList(JArray list, boolean isTopLevel) {
      long start = currentSize;
      writeList(list);
      writeUnsignedVarInt(Type.LST, currentSize - start);
      if (isTopLevel && !isFirst) {
        long delta = currentSize - lastEnd;
        if (currentSize - delta < 0) throw new RuntimeException("Uh oh");
        writeUnsignedVarInt(Type.EXT, delta);
      }
    }

    private void encodeSchemaMap(JObject map, JArray keys) {
      long start = currentSize;
      List<Value> values = map.sortedValues();
      for (int index = values.size() - 1; index >= 0; index--)
        encodeAny(values.get(index));

      long target = encodeAny(keys, true);
      writeUnsignedVarInt(Type.MAP, currentSize - start);
      writeUnsignedVarInt(Type.EXT, currentSize - target);
    }

    private void encodeMap(JObject map, boolean isTopLevel) {
      long start = currentSize;
      String key = schemaKeyHash(map);
      long schemaCount = schemaCounts.getOrDefault(key, 0L);
      if (schemaCount > 1 && (!isTopLevel || isFirst)) {
        encodeSchemaMap(map, new JArray(map.sortedKeys()));
        return;
      }
      List<Map.Entry<Value, Value>> entries = map.sortedEntries();
      for (int i = entries.size() - 1; i >= 0; i--) {
        Map.Entry<Value, Value> entry = entries.get(i);
        encodeAny(entry.getValue());
        encodeAny(entry.getKey());
      }
      writeUnsignedVarInt(Type.MAP, currentSize - start);
      if (isTopLevel && !isFirst) {
        writeUnsignedVarInt(Type.EXT, 0);
        long delta = currentSize - lastEnd;
        if (currentSize - delta < 0) throw new RuntimeException("Uh oh");

        writeUnsignedVarInt(Type.EXT, delta);
      }
    }
  }

  public static class Decoder {
    public Decoder(FileWrapper encoded) {
      this(encoded, false);
    }

    public Decoder(FileWrapper encoded, boolean debug) {
      this.encoded = encoded;
      this.debug = debug;
      reset();
    }

    private final FileWrapper encoded;
    private long offset;

    private boolean debug;

    public HashMap<Jsonb.Type, Integer> getDecodeCounts() {
      return decodeCounts;
    }

    private final HashMap<Jsonb.Type, Integer> decodeCounts = new HashMap<>();

    private void reset() {
      this.offset = this.encoded.length();
      if (this.offset == 0) throw new RuntimeException("Cannot decode, the data is missing");
      for (Jsonb.Type type : Jsonb.Type.values())
        decodeCounts.put(type, 0);
    }

    public enum DecodeType {
      GET,
      KEYS,
      TYPE,
      EXISTS
    }

    /*
     * Returns the value itself if decode type is GET.
     * Returns JArray of keys if decode type is KEYS.
     * Returns JString if decode type is TYPE.
     * Returns JBool if decode type is EXISTS.
     */
    public Value decode() {
      return decode(List.of(), DecodeType.GET);
    }

    /*
     * Returns the value itself if decode type is GET.
     * Returns JArray of keys if decode type is KEYS.
     * Returns JString if decode type is TYPE.
     * Returns JBool if decode type is EXISTS.
     */
    public Value decode(DecodeType decodeType) {
      return decode(List.of(), decodeType);
    }

    /*
     * Returns the value itself if decode type is GET.
     * Returns JArray of keys if decode type is KEYS.
     * Returns JString if decode type is TYPE.
     * Returns JBool if decode type is EXISTS.
     */
    public Value decode(final List<Value> path) {
      return decode(path, DecodeType.GET);
    }

    /*
     * Returns the value itself if decode type is GET.
     * Returns JArray of keys if decode type is KEYS.
     * Returns JString if decode type is TYPE.
     * Returns JBool if decode type is EXISTS.
     */
    public Value decode(final List<Value> path, DecodeType decodeType) {
      reset();
      Value value = innerDecode(path, decodeType);
      if (debug) decodeCounts.put(value.getType(), decodeCounts.get(value.getType()) + 1);
      Value pathValue = getAtPath(value, path, decodeType.equals(DecodeType.EXISTS));
      if (decodeType.equals(DecodeType.GET)) return pathValue;
      if (decodeType.equals(DecodeType.TYPE)) return new JString(pathValue.getType().name());
      if (decodeType.equals(DecodeType.KEYS)) return new JArray(getKeys(pathValue));
      if (decodeType.equals(DecodeType.EXISTS))
        return new JBoolean(!pathValue.getType().equals(Jsonb.Type.EMPTY));
      throw new RuntimeException("Unknown decode type " + decodeType);
    }

    private Value innerDecode(DecodeType decodeType) {
      return innerDecode(List.of(), decodeType);
    }

    private Value innerDecode(final List<Value> path, DecodeType decodeType) {
      Pair<Integer, Type> types = getTypes();
      int extCount = types.getFirst();
      Type type = types.getSecond();
      if (extCount == 0) {
        if (type.equals(Type.NUM)) {
          Value value = new JNumber(readSignedVarInt(Type.NUM));
          if (!path.isEmpty()) throw new RuntimeException("Cannot get " + path + " of " + value.toPrettyString());
          return value;
        }
        if (type.equals(Type.STR)) {
          Value value = decodeStr(readUnsignedVarInt(Type.STR));
          if (!path.isEmpty()) throw new RuntimeException("Cannot get " + path + " of " + value.toPrettyString());
          return value;
        }
        if (type.equals(Type.BIN)) {
          Value value = decodeBin(readUnsignedVarInt(Type.BIN));
          if (!path.isEmpty()) throw new RuntimeException("Cannot get " + path + " of " + value.toPrettyString());
          return value;
        }
        if (type.equals(Type.LST))
          return decodeList(readUnsignedVarInt(Type.LST), 0, path, decodeType);
        if (type.equals(Type.MAP))
          return decodeMap(readUnsignedVarInt(Type.MAP), 0, path, decodeType);
        if (type.equals(Type.PTR))
          return decodePtr(readUnsignedVarInt(Type.PTR), path, decodeType);
        if (type.equals(Type.REF)) {
          Value value = decodeRef(readUnsignedVarInt(Type.REF), decodeType);
          if (!path.isEmpty()) throw new RuntimeException("Cannot get " + path + " of " + value.toPrettyString());
          return value;
        }
        throw new RuntimeException("Unknown type: " + type);
      }
      if (extCount == 1) {
        if (type.equals(Type.NUM)) {
          long power = readSignedVarInt(Type.EXT);
          long base = readSignedVarInt(Type.NUM);
          Value value = new JNumber(base + "E" + power);
          if (!path.isEmpty()) throw new RuntimeException("Cannot get " + path + " of " + value.toPrettyString());
          return value;
        }
        if (type.equals(Type.STR)) {
          long count = readUnsignedVarInt(Type.EXT);
          long size = readUnsignedVarInt(Type.STR);
          Value value = decodeStringChain(count, size, decodeType);
          if (!path.isEmpty()) throw new RuntimeException("Cannot get " + path + " of " + value.toPrettyString());
          return value;
        }
        if (type.equals(Type.LST)) {
          long delta = readUnsignedVarInt(Type.EXT);
          long target = offset - delta;
          if (target < 0) throw new RuntimeException("Target cannot be less then 0");
          long length = readUnsignedVarInt(Type.LST);
          return decodeList(length, target, path, decodeType);
        }
        if (type.equals(Type.MAP)) {
          long delta = readUnsignedVarInt(Type.EXT);
          long target = offset - delta;
          if (target < 0) throw new RuntimeException("Target cannot be less then 0");
          long length = readUnsignedVarInt(Type.MAP);
          return decodeSchemaMap(length, target, path, decodeType);
        }
        throw new RuntimeException("Unknown type with 1 EXT: " + type);
      }
      if (extCount == 2) {
        if (type.equals(Type.MAP)) {
          long delta = readUnsignedVarInt(Type.EXT);
          readUnsignedVarInt(Type.EXT);
          long target = offset - delta + 1;
          if (target < 0) throw new RuntimeException("Target cannot be less then 0");
          long length = readUnsignedVarInt(Type.MAP);
          return decodeMap(length, target, path, decodeType);
        }
        throw new RuntimeException("Unknown type with 2 EXT: " + type);
      }
      throw new RuntimeException("Unsupported EXT count: " + extCount);
    }

    private void skipDecode(DecodeType decodeType) {
      long startOffset = offset;
      Pair<Integer, Type> types = getTypes();
      int extCount = types.getFirst();
      Type type = types.getSecond();
      if (extCount == 0) {
        if (type.equals(Type.NUM) || type.equals(Type.PTR) || type.equals(Type.REF))
          skipVarInt();
        else {
          long skip = readUnsignedVarInt(type);
          offset -= skip;
        }
      } else if (extCount == 1) {
        if (type.equals(Type.NUM)) {
          skipVarInt();
          skipVarInt();
        } else if (type.equals(Type.STR)) {
          readUnsignedVarInt(Type.EXT);
          long size = readUnsignedVarInt(Type.STR);
          offset -= size;
        } else if (type.equals(Type.LST)) {
          readUnsignedVarInt(Type.EXT);
          long length = readUnsignedVarInt(Type.LST);
          offset -= length;
        } else if (type.equals(Type.MAP)) {
          readUnsignedVarInt(Type.EXT);
          long length = readUnsignedVarInt(Type.MAP);
          offset -= length;
        } else throw new RuntimeException("Unknown type with 1 EXT: " + type);
      } else if (extCount == 2) {
        if (type.equals(Type.MAP)) {
          readUnsignedVarInt(Type.EXT);
          readUnsignedVarInt(Type.EXT);
          long length = readUnsignedVarInt(Type.MAP);
          offset -= length;
        } else throw new RuntimeException("Unknown type with 2 EXT: " + type);
      } else throw new RuntimeException("Unsupported EXT count: " + extCount);
      long result = offset;
      if (debug) {
        offset = startOffset;
        debug = false;
        innerDecode(decodeType);
        debug = true;
        long target = offset;
        if (target != result) {
          // Here for when the error happens, since the first thing to finding out why is to step through them:
//        offset = startOffset;
//        innerDecode(decodeType);
//        offset = startOffset;
//        skipDecode(decodeType);
          throw new RuntimeException("skipDecode() skipped " + (startOffset - result) + " but should have skipped " + (startOffset - target));
        }
      }
    }

    private JString decodeStringChain(long count, long length, DecodeType decodeType) {
      long last = offset - length;
      if (last < 0) throw new RuntimeException("Unexpected end of buffer");
      List<Value> items = new ArrayList<>();
      while (offset > last) items.add(innerDecode(decodeType));

      if (items.size() != count)
        throw new Error("String chain count mismatch: expected ${count} but got " + items.size());

      StringBuilder builder = new StringBuilder();
      for (Value item : items)
        if (item instanceof JString str) builder.append(str.value);
        else throw new RuntimeException("Non string item in string chain: " + item.toPrettyString());

      return new JString(builder.toString());
    }

    /*
     * If the path is empty and:
     * * decode type is TYPE or EXISTS -> returns an empty JObject.
     * * decode type is KEYS -> the JObject with the values replaced with JEmpty.
     * Otherwise returns a JObject with all values except at the index replaced with JEmpty.
     */
    private JObject decodeSchemaMap(long length, long target, final List<Value> path, DecodeType decodeType) {
      Value pathKey = null;
      if (!path.isEmpty()) pathKey = path.getFirst();
      long savedOffset = offset;
      offset = target;
      // The keys aren't needed if the path is empty and the decode type is TYPE or EXISTS, and this is the easiest way to skip them.
      JArray keys = (JArray) innerDecode(path.isEmpty() && (decodeType.equals(DecodeType.TYPE) || decodeType.equals(DecodeType.EXISTS)) ? DecodeType.TYPE : DecodeType.GET);
      offset = savedOffset;

      HashMap<Value, Value> obj = new HashMap<>();
      int count = 0;
      long last = offset - length;
      if (last < 0) throw new RuntimeException("Unexpected end of buffer");
      while (offset > last) {
        if (offset == target) {
          // We want to ignore the schema keys if they are inline
          long keysSize = readUnsignedVarInt(Type.LST);
          offset -= keysSize;
          continue;
        }
        Value key = keys.values.get(count);
        count++;
        Value value;

        boolean isTargetedKey = pathKey == null || pathKey.equals(key);
        boolean doesDecodeTypeNeedValues = decodeType.equals(DecodeType.GET);
        boolean shouldDecode = isTargetedKey && (!path.isEmpty() || doesDecodeTypeNeedValues);
        if (shouldDecode) {
          value = innerDecode(path.isEmpty() ? path : path.subList(1, path.size()), decodeType);
          if (debug) decodeCounts.put(value.getType(), decodeCounts.get(value.getType()) + 1);
        } else {
          value = new JEmpty();
          skipDecode(decodeType);
        }
        obj.put(key, value);
      }
      return new JObject(obj);
    }

    private JString decodeStr(long length) {
      if (length == 0) return new JString("");
      long start = offset - length;
      if (start < 0) throw new RuntimeException("Unexpected end of buffer");
      String str = new String(encoded.slice(start, offset), StandardCharsets.UTF_8);
      offset -= length;
      return new JString(str);
    }

    private JBinary decodeBin(long length) {
      if (length == 0) return new JBinary(new byte[]{});
      long start = offset - length;
      if (start < 0) throw new RuntimeException("Unexpected end of buffer");
      JBinary bin = new JBinary(encoded.slice(start, offset));
      offset -= length;
      return bin;
    }

    /*
     * If the path is empty and:
     * * decode type is TYPE or EXISTS -> returns an empty JArray.
     * * decode type is KEYS -> the JArray with the values replaced with JEmpty.
     * Otherwise returns a JArray with all values except at the index replaced with JEmpty.
     */
    private JArray decodeList(long length, long chainPtr, final List<Value> path, DecodeType decodeType) {
      int indexToDecode = -1;
      if (!path.isEmpty())
        if (path.getFirst() instanceof JNumber num) indexToDecode = num.getInt();
        else throw new RuntimeException("Cannot index array by " + path.getFirst().toPrettyString());

      JArray chainedArr = null;
      if (chainPtr > 0) {
        long savedOffset = offset;
        offset = chainPtr;
        chainedArr = (JArray) innerDecode(path, decodeType);
        offset = savedOffset;
      }

      long last = offset - length;
      if (last < 0) throw new RuntimeException("Unexpected end of buffer");
      List<Value> arr = new ArrayList<>();
      int itemIndex = 0;
      if (chainedArr != null) itemIndex += chainedArr.values.size();
      while (offset > last) {
        boolean isTargetedIndex = indexToDecode == -1 || indexToDecode == itemIndex;
        boolean doesDecodeTypeNeedValues = decodeType.equals(DecodeType.GET);
        boolean shouldDecode = isTargetedIndex && (!path.isEmpty() || doesDecodeTypeNeedValues);
        if (shouldDecode) {
          Value item = innerDecode(path.isEmpty() ? path : path.subList(1, path.size()), decodeType);
          if (debug) decodeCounts.put(item.getType(), decodeCounts.get(item.getType()) + 1);
          arr.add(item);
        } else {
          arr.add(new JEmpty());
          skipDecode(decodeType);
        }
        itemIndex++;
      }

      if (chainedArr != null) {
        List<Value> joinedList = new ArrayList<>();
        joinedList.addAll(chainedArr.values);
        joinedList.addAll(arr);
        return new JArray(joinedList);
      }

      return new JArray(arr);
    }

    /*
     * If the path is empty and:
     * * decode type is TYPE or EXISTS -> returns an empty JObject.
     * * decode type is KEYS -> the JObject with the values replaced with JEmpty.
     * Otherwise returns a JObject with all values except at the key replaced with JEmpty.
     */
    private JObject decodeMap(long length, long chainPtr, final List<Value> path, DecodeType decodeType) {
      Value pathKey = null;
      if (!path.isEmpty()) pathKey = path.getFirst();

      JObject chainedObj = null;

      if (chainPtr > 0) {
        long savedOffset = offset;
        offset = chainPtr;
        Value temp = innerDecode(path, decodeType);
        chainedObj = (JObject) temp;
        offset = savedOffset;
      }

      long last = offset - length;
      if (last < 0) throw new RuntimeException("Unexpected end of buffer");
      HashMap<Value, Value> obj = new HashMap<>();
      while (offset > last) {
        if (path.isEmpty() && (decodeType.equals(DecodeType.TYPE) || decodeType.equals(DecodeType.EXISTS))) {
          skipDecode(decodeType);
          skipDecode(decodeType);
          continue;
        }

        Value key = innerDecode(DecodeType.GET);
        if (debug) decodeCounts.put(key.getType(), decodeCounts.get(key.getType()) + 1);

        Value value;

        boolean isTargetedKey = pathKey == null || pathKey.equals(key);
        boolean doesDecodeTypeNeedValues = decodeType.equals(DecodeType.GET);
        boolean shouldDecode = isTargetedKey && (!path.isEmpty() || doesDecodeTypeNeedValues);
        if (shouldDecode) {
          value = innerDecode(path.isEmpty() ? path : path.subList(1, path.size()), decodeType);
          if (debug) decodeCounts.put(value.getType(), decodeCounts.get(value.getType()) + 1);
        } else {
          value = new JEmpty();
          skipDecode(decodeType);
        }
        obj.put(key, value);
      }

      if (chainPtr > 0) {
        HashMap<Value, Value> joinedObj = new HashMap<>();
        joinedObj.putAll(chainedObj.entries);
        joinedObj.putAll(obj);
        return new JObject(joinedObj);
      }

      return new JObject(obj);
    }

    private Value decodePtr(long delta, List<Value> path, DecodeType decodeType) {
      long savedOffset = offset;
      offset = offset - delta;
      if (offset < 0) throw new RuntimeException("Target cannot be less then 0");
      Value value = innerDecode(path, decodeType);
      offset = savedOffset;
      return value;
    }

    private Value decodeRef(long index, DecodeType decodeType) {
      if (index == 0) return new JNull();
      if (index == 1) return new JBoolean(true);
      if (index == 2) return new JBoolean(false);
      throw new RuntimeException("Unknown ref index: " + index);
    }

    // Return a count of EXT types followed by the base type
    private Pair<Integer, Type> getTypes() {
      int count = 0;
      long savedOffset = offset;
      while (true) {
        if (offset < 1) throw new RuntimeException("Unexpected end of buffer");
        byte last = encoded.get(offset - 1);
        Type type = Type.values()[(last & 0xff) >> 5];
        if (!type.equals(Type.EXT)) {
          offset = savedOffset;
          return new Pair<>(count, type);
        }
        count++;
        skipVarInt();
      }
    }

    private void skipVarInt() {
      if (offset < 1) throw new RuntimeException("Unexpected end of buffer");
      byte last = encoded.get(offset - 1);
      short low = (short) (last & 0b11111);
      offset--;
      if (low == 28) offset--;
      else if (low == 29) offset -= 2;
      else if (low == 30) offset -= 4;
      else if (low == 31) offset -= 8;
    }

    private long readUnsignedVarInt(Type type) {
      if (offset < 1) throw new RuntimeException("Unexpected end of buffer");
      byte last = encoded.get(offset - 1);
      Type subType = Type.values()[(last & 0xff) >> 5];
      if (!type.equals(subType)) throw new RuntimeException("Expected type " + type + " but got " + subType);
      offset--;
      short low = (short) (last & 0b11111);
      if (low < 28)
        return low;
      else if (low == 28) {
        long value = ByteBuffer.wrap(new byte[]{0, encoded.get(offset - 1)}).getShort() & 0xff;
        offset--;
        return value;
      } else if (low == 29) {
        long value = ByteBuffer.wrap(encoded.slice(offset - 2, offset)).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff;
        offset -= 2;
        return value;
      } else if (low == 30) {
        long value = ByteBuffer.wrap(encoded.slice(offset - 4, offset)).order(ByteOrder.LITTLE_ENDIAN).getInt();
        if (value < 0)
          throw new RuntimeException("Unsigned numbers can never be negative: " + value);
        offset -= 4;
        return value;
      }
      // small == 31
      long value = ByteBuffer.wrap(encoded.slice(offset - 8, offset)).getLong();
      if (value < 0)
        throw new RuntimeException("Unsigned numbers can never be negative: " + value);
      offset -= 8;
      return value;
    }

    private long readSignedVarInt(Type type) {
      if (offset < 1) throw new RuntimeException("Unexpected end of buffer");
      byte first = encoded.get(offset - 1);
      offset--;
      short high = (short) (first >> 5);
      if (type.ordinal() != high) throw new RuntimeException("Expected type " + type + " but got " + high);

      short low = (short) (first & 0b11111);
      if (low < 28) {
        // zigzag decode small values in single byte
        return low >> 1 ^ -(low & 1);
      } else if (low == 28) {
        long value = ByteBuffer.wrap(encoded.slice(offset - 1, offset)).order(ByteOrder.LITTLE_ENDIAN).get();
        offset--;
        return value;
      } else if (low == 29) {
        long value = ByteBuffer.wrap(encoded.slice(offset - 2, offset)).order(ByteOrder.LITTLE_ENDIAN).getShort();
        offset -= 2;
        return value;
      } else if (low == 30) {
        long value = ByteBuffer.wrap(encoded.slice(offset - 4, offset)).order(ByteOrder.LITTLE_ENDIAN).getInt();
        offset -= 4;
        return value;
      }
      // small == 31
      long value = ByteBuffer.wrap(encoded.slice(offset - 8, offset)).order(ByteOrder.LITTLE_ENDIAN).getLong();
      offset -= 8;
      return value;
    }
  }

  // Input is an integer string.
  // returns base and number of zeroes that were trimmed
  private static long[] trimZeroes(String str) {
    String trimmed = str.replaceAll("0+$", "");
    int zeroCount = str.length() - trimmed.length();
    return new long[]{Long.parseLong(trimmed), zeroCount};
  }

  // Given a double value, split it into a base and power of 10.
  // For example, 1234.5678 would be split into 12345678 and -4.
  private static long[] splitNumber(double val) {
    if (isInteger(val)) {
      if (Math.abs(val) < 10) return new long[]{(long) val, 0};
      if (Math.abs(val) < 9.999999999999999e20) return trimZeroes(String.valueOf((long) val));
    }

    // Try decimal representation first
    String decStr = String.format("%.14f", val).replaceAll("0+$", "");
    Pattern decPattern = Pattern.compile("^([-+]?\\d+)(?:\\.(\\d+))?$");
    Matcher decMatcher = decPattern.matcher(decStr);

    if (decMatcher.matches()) {
      String intPart = decMatcher.group(1) != null ? decMatcher.group(1) : "";
      String fracPart = decMatcher.group(2) != null ? decMatcher.group(2) : "";
      long b1 = Long.parseLong(intPart + fracPart);
      int e1 = -fracPart.length();

      if (e1 == 0) {
        return new long[]{b1, 0};
      }

      long[] splitResult = splitNumber(b1);
      long b2 = splitResult[0];
      long e2 = splitResult[1];
      return new long[]{b2, e1 + e2};
    }

    // Then try scientific notation
    String sciStr = String.format("%.14e", val);
    Pattern sciPattern = Pattern.compile("^([+-]?\\d+)(?:\\.(\\d+))?[eE]([+-]?\\d+)$");
    Matcher sciMatcher = sciPattern.matcher(sciStr);

    if (sciMatcher.matches()) {
      // Count the decimal places
      String fracPart = sciMatcher.group(2) != null ? sciMatcher.group(2) : "";
      int e1 = -fracPart.length();

      // Parse the exponent
      String expStr = sciMatcher.group(3) != null ? sciMatcher.group(3) : "0";
      int e2 = Integer.parseInt(expStr);

      // Parse left of e as integer with zeroes trimmed
      String intPart = sciMatcher.group(1) != null ? sciMatcher.group(1) : "";
      long[] trimResult = trimZeroes(intPart + fracPart);
      long b1 = trimResult[0];
      int e3 = (int) trimResult[1];

      return new long[]{b1, e1 + e2 + e3};
    }

    throw new IllegalArgumentException("Invalid number format: " + val);
  }

  private static boolean isInteger(double val) {
    return val == Math.floor(val) && !Double.isInfinite(val);
  }

  private static long[] splitNumber(JNumber val) {
    return splitNumber(val.getDouble());
  }

  private static String toHex(byte[] buf) {
    StringBuilder sb = new StringBuilder();
    for (byte b : buf)
      sb.append(String.format("%02x", b & 0xff));
    return sb.toString();
  }

  private static List<List<Value>> getPaths(Value value) {
    return getPaths(value, -1);
  }

  private static List<List<Value>> getPaths(Value value, int depth) {
    List<List<Value>> paths = new ArrayList<>();
    paths.add(List.of());
    if (value instanceof JArray arr) {
      for (int index = 0; index < arr.values.size(); index++) {
        Value item = arr.values.get(index);
        if (depth > 0 || depth == -1) {
          List<List<Value>> subPaths = getPaths(item, depth == -1 ? -1 : depth - 1);
          for (List<Value> path : subPaths) {
            List<Value> newPath = new ArrayList<>();
            newPath.add(new JNumber(index));
            newPath.addAll(path);
            paths.add(newPath);
          }
        }
        paths.add(List.of(new JNumber(index)));
      }
    }
    if (value instanceof JObject obj) {
      for (Map.Entry<Value, Value> entry : obj.sortedEntries()) {
        if (depth > 0 || depth == -1) {
          List<List<Value>> subPaths = getPaths(entry.getValue(), depth == -1 ? -1 : depth - 1);
          for (List<Value> path : subPaths) {
            List<Value> newPath = new ArrayList<>();
            newPath.add(entry.getKey());
            newPath.addAll(path);
            paths.add(newPath);
          }
        }
        paths.add(List.of(entry.getKey()));
      }
    }
    return paths;
  }

  private static Value getAtPath(Value value, List<Value> path) {
    return getAtPath(value, path, false);
  }

  private static Value getAtPath(Value value, List<Value> path, boolean failSoft) {
    Value lastValue = value;
    for (Value part : path)
      if (lastValue instanceof JArray arr)
        if (part instanceof JNumber num && arr.values.size() > num.getInt())
          lastValue = arr.values.get(num.getInt());
        else if (failSoft) lastValue = new JEmpty();
        else throw new RuntimeException("Cannot get " + path + " for value " + value.toPrettyString());
      else if (lastValue instanceof JObject obj)
        if (obj.get(part) == null)
          if (failSoft) lastValue = new JEmpty();
          else throw new RuntimeException("Cannot get " + path + " for value " + value.toPrettyString());
        else
          lastValue = obj.get(part);
      else if (failSoft) lastValue = new JEmpty();
      else throw new RuntimeException("Cannot get " + path + " for value " + value.toPrettyString());
    return lastValue;
  }

  private static List<Value> getKeys(Value value) {
    if (value instanceof JArray arr) {
      List<Value> keys = new ArrayList<>();
      for (int index = 0; index < arr.values.size(); index++)
        keys.add(new JNumber(index));
      return keys;
    }
    if (value instanceof JObject obj)
      return obj.sortedKeys();
    throw new RuntimeException("Type " + value.getType().name() + " has no keys");
  }

  /**
   * Modifies mapA in place.
   */
  private static <K, V> void addAll(Map<K, V> mapA, Map<K, V> mapB, BiFunction<V, V, V> addFunc) {
    for (Map.Entry<K, V> entry : mapB.entrySet()) {
      K key = entry.getKey();
      if (mapA.containsKey(key)) mapA.put(entry.getKey(), addFunc.apply(mapA.get(key), entry.getValue()));
      else mapA.put(key, entry.getValue());
    }
  }

  private static @Nonnull Map<Jsonb.Type, Integer> getIdealDecodeCounts(Value value, List<Value> path, Decoder.DecodeType decodeType) {
    Map<Jsonb.Type, Integer> result = new HashMap<>();
    for (Jsonb.Type type : Jsonb.Type.values())
      result.put(type, 0);
    if (path.isEmpty())
      return switch (decodeType) {
        case GET -> switch (value.getType()) {
          case ARRAY -> {
            result.put(value.getType(), result.get(value.getType()) + 1);
            for (Value subValue : ((JArray) value).values)
              addAll(result, getIdealDecodeCounts(subValue, List.of(), Decoder.DecodeType.GET), Integer::sum);
            yield result;
          }
          case OBJECT -> {
            result.put(value.getType(), result.get(value.getType()) + 1);
            for (Map.Entry<Value, Value> entry : ((JObject) value).entries.entrySet()) {
              addAll(result, getIdealDecodeCounts(entry.getKey(), List.of(), Decoder.DecodeType.GET), Integer::sum);
              addAll(result, getIdealDecodeCounts(entry.getValue(), List.of(), Decoder.DecodeType.GET), Integer::sum);
            }
            yield result;
          }
          default -> {
            result.put(value.getType(), result.get(value.getType()) + 1);
            yield result;
          }
        };
        case KEYS -> {
          // Arrays don't need any extra decoding for keys, since the keys are skip counted.
          if (value.getType().equals(Jsonb.Type.OBJECT)) {
            result.put(value.getType(), result.get(value.getType()) + 1);
            for (Value key : ((JObject) value).entries.keySet())
              addAll(result, getIdealDecodeCounts(key, List.of(), Decoder.DecodeType.GET), Integer::sum);
            yield result;
          }

          result.put(value.getType(), result.get(value.getType()) + 1);
          yield result;
        }
        case TYPE, EXISTS -> {
          result.put(value.getType(), result.get(value.getType()) + 1);
          yield result;
        }
      };

    if (value instanceof JArray arr) {
      int key = ((JNumber) path.getFirst()).getInt();
      for (int index = 0; index < arr.values.size(); index++)
        if (key == index)
          for (Map.Entry<Jsonb.Type, Integer> entry : getIdealDecodeCounts(arr.values.get(index), path.subList(1, path.size()), decodeType).entrySet())
            result.put(entry.getKey(), result.get(entry.getKey()) + entry.getValue());

      result.put(value.getType(), result.get(value.getType()) + 1);
      return result;
    }

    if (value instanceof JObject obj) {
      Value key = path.getFirst();
      for (Map.Entry<Value, Value> entry : obj.sortedEntries()) {
        result.put(entry.getKey().getType(), result.get(entry.getKey().getType()) + 1);
        if ((entry.getKey().equals(key)))
          for (Map.Entry<Jsonb.Type, Integer> subEntry : getIdealDecodeCounts(entry.getValue(), path.subList(1, path.size()), decodeType).entrySet())
            result.put(subEntry.getKey(), result.get(subEntry.getKey()) + subEntry.getValue());
      }
      result.put(value.getType(), result.get(value.getType()) + 1);
      return result;
    }

    result.put(value.getType(), result.get(value.getType()) + 1);
    return result;
  }

  private static class Tests {
    public static void main(String[] args) throws IOException {
      final boolean onlyErrors = false;

      List<Test> tests = new ArrayList<>();
      HashMap<String, Integer> passCounts = new HashMap<>();

      Path fixturesPath = Files.exists(Paths.get("buildSrc")) ? Paths.get("buildSrc", "src", "main", "resources", "fixtures") : Paths.get("src", "main", "resources", "fixtures");

      {
        Path filePath = Paths.get(fixturesPath.toString(), "N2.encode.tibs");
        String rawData = Files.readString(filePath);
        JObject fixtures = (JObject) Jsonb.parse(rawData);

        for (Map.Entry<Value, Value> entry : fixtures.sortedEntries()) {
          String group = ((JString) entry.getKey()).value;
          JArray arr = (JArray) entry.getValue();
          for (int index = 0; index < arr.values.size(); index += 2) {
            tests.add(new EncodeTest("encode " + group + " " + (index / 2 + 1), arr.values.get(index), ((JBinary) arr.values.get(index + 1)).value));
            tests.add(new DecodeTest("decode " + group + " " + (index / 2 + 1) + " (from encoding fixtures)", ((JBinary) arr.values.get(index + 1)).value, arr.values.get(index)));
          }
        }

        for (List<Value> path : getPaths(fixtures))
          tests.add(new RoundTripTest("entire encoded fixtures at path " + path.stream().map(Value::toString).reduce((prev, part) -> prev + "/" + part).orElse(""), getAtPath(fixtures, path)));
      }

      {
        Path filePath = Paths.get(fixturesPath.toString(), "N2.decode.tibs");
        String rawData = Files.readString(filePath);
        JObject fixtures = (JObject) Jsonb.parse(rawData);

        for (Map.Entry<Value, Value> entry : fixtures.sortedEntries()) {
          String group = ((JString) entry.getKey()).value;
          JArray arr = (JArray) entry.getValue();
          for (int index = 0; index < arr.values.size(); index += 2)
            tests.add(new DecodeTest("decode " + group + " " + (index / 2 + 1), ((JBinary) arr.values.get(index)).value, arr.values.get(index + 1)));
        }

        for (List<Value> path : getPaths(fixtures))
          tests.add(new RoundTripTest("entire decode fixtures at path " + path.stream().map(Value::toString).reduce((prev, part) -> prev + "/" + part).orElse(""), getAtPath(fixtures, path)));
      }

      {
        tests.add(new ChainedObjectTest("chained object 1", new JObject[]{
            new JObject(Map.of(new JString("a"), new JNumber("1"))),
            new JObject(Map.of(new JString("b"), new JNumber("2")))
        }));

        tests.add(new ChainedObjectTest("chained object 2", new JObject[]{
            new JObject(Map.of(new JString("a"), new JNumber("1"))),
            new JObject(Map.of(new JString("b"), new JNumber("2"))),
            new JObject(Map.of(new JString("a"), new JNumber("3")))
        }));

        tests.add(new ChainedArrayTest("chained array 1", new JArray[]{
            new JArray(List.of(new JNumber("1"), new JNumber("2"))),
            new JArray(List.of(new JNumber("3"), new JNumber("4"))),
            new JArray(List.of(new JNumber("5"), new JNumber("6"))),
        }));
      }

      List<String> results = new ArrayList<>();
      int totalTestCount = tests.size();
      HashMap<String, Integer> testCounts = new HashMap<>();
      for (Test test : tests)
        testCounts.put(testTypeNames.get(test.getClass()), testCounts.getOrDefault(testTypeNames.get(test.getClass()), 0) + 1);

      runTests(tests, totalTestCount, results, passCounts, onlyErrors);

      int totalPassCount = passCounts.values().stream().reduce(Integer::sum).orElse(0);

      results.add("-".repeat(25));
      if (totalPassCount == 0)
        results.add("\u001B[31m" + totalPassCount + "/" + totalTestCount + " Tests passed.\u001B[0m");
      else if (totalPassCount < totalTestCount)
        results.add("\u001B[33m" + totalPassCount + "/" + totalTestCount + " Tests passed.\u001B[0m");
      else results.add("\u001B[32m" + totalPassCount + "/" + totalTestCount + " Tests passed.\u001B[0m");
      for (String testType : testTypeNames.values()) {
        int passCount = passCounts.getOrDefault(testType, 0);
        int totalCount = testCounts.getOrDefault(testType, 0);
        if (passCount == 0)
          results.add("\u001B[31m" + passCount + "/" + totalCount + " " + testType + " tests passed.\u001B[0m");
        else if (passCount < totalCount)
          results.add("\u001B[33m" + passCount + "/" + totalCount + " " + testType + " tests passed.\u001B[0m");
        else results.add("\u001B[32m" + passCount + "/" + totalCount + " " + testType + " tests passed.\u001B[0m");
      }
      System.out.println(results.stream().reduce((prev, item) -> prev + "\n" + item).get());
    }

    private static void runTests(List<Test> tests, int totalTestCount, List<String> results, HashMap<String, Integer> passCounts, boolean onlyErrors) {
      for (int index = 0; index < tests.size(); index++) {
        Test test = tests.get(index);
        String name = test.name();
        String prettyIndex = "(" + String.format("%0" + String.valueOf(totalTestCount).length() + "d", index + 1) + "/" + totalTestCount + ")";
        boolean testPassed;
        try {
          TestResult result = (TestResult) test.getClass().getMethod("eval", test.getClass(), String.class).invoke(test.getClass(), test, prettyIndex);
          testPassed = result.passed;
          if (!result.passed)
            results.add(result.result);
        } catch (Exception e) {
          String msg;
          if (e instanceof InvocationTargetException invocationTargetException)
            msg = invocationTargetException.getTargetException().getMessage();
          else msg = e.getMessage();
          testPassed = false;
          results.add("\u001B[31m" + prettyIndex + " Test \"" + name + "\" failed:\n" + msg + "\nAt: " + Arrays.stream(e.getStackTrace()).map(StackTraceElement::toString).reduce((prev, item) -> prev + "\n" + item) + "\u001B[0m");
        }
        if (testPassed) {
          passCounts.put(testTypeNames.get(test.getClass()), passCounts.getOrDefault(testTypeNames.get(test.getClass()), 0) + 1);
          if (!onlyErrors)
            results.add("\u001B[32m" + prettyIndex + " " + testTypeNames.get(test.getClass()) + " test \"" + name + "\" passed.\u001B[0m");
        }
        System.out.println(results.getLast());
      }
    }

    private interface Test {
      String name();
    }

    private record TestResult(boolean passed, String result) {
    }

    private static final Map<Class<? extends Test>, String> testTypeNames = Map.of(
        EncodeTest.class, "Encoding",
        DecodeTest.class, "Decoding",
        ChainedObjectTest.class, "Chained object",
        ChainedArrayTest.class, "Chained array",
        RoundTripTest.class, "Round trip"
    );

    private record EncodeTest(String name, Value value, byte[] target) implements Test {
      public static TestResult eval(EncodeTest test, String prettyIndex) {
        String targetHex = toHex(test.target);
        Encoder encoder = new Encoder();
        encoder.encode(test.value);
        byte[] encoded = encoder.flush();
        String encodedHex = toHex(encoded);
        if (targetHex.equals(encodedHex))
          return new TestResult(true, "");
        return new TestResult(false, "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" + "Expected " + targetHex + ",\nGot " + encodedHex + ".\u001B[0m");

      }
    }

    private record DecodeTest(String name, byte[] value, Value target) implements Test {
      public static TestResult eval(DecodeTest test, String prettyIndex) {
        Value target = test.target;
        for (List<Value> path : getPaths(target)) {
          Value decoded = new Decoder(new FileWrapper(test.value)).decode(path, Decoder.DecodeType.GET);
          Value subTarget = getAtPath(target, path);
          if (!subTarget.equals(decoded))
            return new TestResult(false, "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" +
                "Expected " + subTarget.toPrettyString() +
                ",\nGot " + decoded.toPrettyString() +
                ",\nAt path " + path.stream().map(Value::toString).reduce((prev, item) -> prev + "/" + item).orElse("") +
                "\nFor value " + target.toPrettyString() + "\u001B[0m");
        }
        return new TestResult(true, "");
      }
    }

    private record ChainedObjectTest(String name, JObject[] values) implements Test {
      public static TestResult eval(ChainedObjectTest test, String prettyIndex) {
        HashMap<Value, Value> targetMap = new HashMap<>();
        for (JObject obj : test.values)
          targetMap.putAll(obj.entries);
        JObject target = new JObject(targetMap);
        Encoder encoder = new Encoder();
        for (JObject obj : test.values)
          encoder.encode(obj);
        byte[] encoded = encoder.flush();
        for (List<Value> path : getPaths(target)) {
          Value decoded = new Decoder(new FileWrapper(encoded)).decode(path, Decoder.DecodeType.GET);
          Value subTarget = getAtPath(target, path);
          if (!subTarget.equals(decoded))
            return new TestResult(false,
                "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" +
                    "Expected " + subTarget.toPrettyString() +
                    ",\nGot " + decoded.toPrettyString() +
                    ",\nAt path " + path.stream().map(Value::toString).reduce((prev, item) -> prev + "/" + item).orElse("") +
                    "\nFor value " + target.toPrettyString() + "\u001B[0m");
        }
        return new TestResult(true, "");
      }
    }

    private record ChainedArrayTest(String name, JArray[] values) implements Test {
      public static TestResult eval(ChainedArrayTest test, String prettyIndex) {
        List<Value> targetArr = new ArrayList<>();
        for (JArray arr : test.values)
          targetArr.addAll(arr.values);
        JArray target = new JArray(targetArr);
        Encoder encoder = new Encoder();
        for (JArray arr : test.values)
          encoder.encode(arr);
        byte[] encoded = encoder.flush();
        for (List<Value> path : getPaths(target)) {
          Value decoded = new Decoder(new FileWrapper(encoded)).decode(path, Decoder.DecodeType.GET);
          Value subTarget = getAtPath(target, path);
          if (!subTarget.equals(decoded))
            return new TestResult(false, "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" +
                "Expected " + subTarget.toPrettyString() +
                ",\nGot " + decoded.toPrettyString() +
                ",\nAt path " + path.stream().map(Value::toString).reduce((prev, item) -> prev + "/" + item).orElse("") +
                "\nFor value " + target.toPrettyString() + "\u001B[0m");
        }
        return new TestResult(true, "");
      }
    }

    private record RoundTripTest(String name, Value value) implements Test {
      public static TestResult eval(RoundTripTest test, String prettyIndex) {
        for (List<Value> outerPath : getPaths(test.value)) {
          Value subValue = getAtPath(test.value, outerPath);
          Encoder encoder = new Encoder();
          encoder.encode(subValue);
          byte[] encoded = encoder.flush();
          for (List<Value> innerPath : getPaths(subValue)) {
            Value subTarget = getAtPath(subValue, innerPath);
            {
              Value decoded = new Decoder(new FileWrapper(encoded)).decode(innerPath, Decoder.DecodeType.GET);
              if (!decoded.equals(subTarget))
                return new TestResult(false,
                    "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" +
                        "Expected " + subTarget.toPrettyString() +
                        ",\nGot " + decoded.toPrettyString() +
                        ",\nAt path " + innerPath.stream().map(Value::toString).reduce((prev, item) -> prev + "/" + item).orElse("") +
                        "\nFor value " + subValue.toPrettyString() + "\u001B[0m");
            }
            {
              if (subTarget instanceof JArray || subTarget instanceof JObject) {
                Value decoded = new Decoder(new FileWrapper(encoded)).decode(innerPath, Decoder.DecodeType.KEYS);
                JArray targetKeys = new JArray(getKeys(subTarget));
                if (!(decoded instanceof JArray arr && arr.equals(targetKeys)))
                  return new TestResult(false, "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" +
                      "Expected keys " + targetKeys.toPrettyString() +
                      ",\nGot " + decoded.toPrettyString() +
                      ",\nAt path " + innerPath.stream().map(Value::toString).reduce((prev, item) -> prev + "/" + item).orElse("") +
                      "\nFor value " + subValue.toPrettyString() + "\u001B[0m");
              }
            }
            {
              Value decoded = new Decoder(new FileWrapper(encoded)).decode(innerPath, Decoder.DecodeType.TYPE);
              Jsonb.Type targetType = subTarget.getType();
              if (!(decoded instanceof JString str && Jsonb.Type.valueOf(str.value).equals(targetType)))
                return new TestResult(false, "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" +
                    "Expected type " + targetType.name() +
                    ",\nGot " + decoded.toPrettyString() +
                    ",\nAt path " + innerPath.stream().map(Value::toString).reduce((prev, item) -> prev + "/" + item).orElse("") +
                    "\nFor value " + subValue.toPrettyString() + "\u001B[0m");
            }
            for (Decoder.DecodeType decodeType : Decoder.DecodeType.values()) {
              if (!decodeType.equals(Decoder.DecodeType.KEYS) || subTarget instanceof JArray || subTarget instanceof JObject) {
                Decoder decoder = new Decoder(new FileWrapper(encoded), true);
                decoder.decode(innerPath, decodeType);
                Map<Jsonb.Type, Integer> decodeCounts = decoder.getDecodeCounts();
                Map<Jsonb.Type, Integer> idealDecodeCounts = getIdealDecodeCounts(subValue, innerPath, decodeType);
                if (!decodeCounts.equals(idealDecodeCounts))
                  return new TestResult(false, "\u001B[31m" + prettyIndex + " Test \"" + test.name + "\" failed:\n" +
                      "Expected counts " + idealDecodeCounts.entrySet().stream().map(entry -> entry.getKey().name() + ": " + entry.getValue()).reduce((prev, item) -> prev + ", " + item).orElse("") +
                      ",\nGot             " + decodeCounts.entrySet().stream().map(entry -> entry.getKey().name() + ": " + entry.getValue()).reduce((prev, item) -> prev + ", " + item).orElse("") +
                      ",\nAt path " + innerPath.stream().map(Value::toString).reduce((prev, item) -> prev + "/" + item).orElse("") +
                      "\nFor value " + subValue.toPrettyString() +
                      "\nFor type " + decodeType.name() + "\u001B[0m");
              }
            }
          }
        }
        return new TestResult(true, "");
      }
    }
  }
}
