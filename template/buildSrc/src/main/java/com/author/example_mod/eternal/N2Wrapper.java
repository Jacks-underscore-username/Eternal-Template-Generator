package com.author.example_mod.eternal;

import com.author.example_mod.eternal.storageFormats.FileWrapper;
import com.author.example_mod.eternal.storageFormats.Jsonb.*;
import com.author.example_mod.eternal.storageFormats.N2;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

public class N2Wrapper {

  public static String getExtension() {
    return "n2";
  }

  private static N2Wrapper instance = null;

  public static N2Wrapper getInstance() {
    if (instance == null) throw new RuntimeException("No instance has been created yet.");
    return instance;
  }

  public N2Wrapper(Path filePath) {
    try {
      if (!Files.exists(filePath))
        Files.write(filePath, new byte[]{});
    } catch (IOException e) {
      System.err.println("Error writing byte array to file: " + e.getMessage());
    }
    this.filePath = filePath;
    instance = this;
  }

  private final Path filePath;

  private final N2.Encoder encoder = new N2.Encoder();

  /**
   * Creates a new Decoder with its own FileWrapper for each call.
   * This is critical for thread-safety: both Decoder (mutable offset) and
   * FileWrapper (RandomAccessFile seek/read) are stateful and not safe to
   * share across concurrent threads.
   */
  private N2.Decoder newDecoder() {
    return new N2.Decoder(new FileWrapper(filePath));
  }

  public void scan(Value value) {
    encoder.countSchema(value);
  }

  public void encode(Value value, boolean hasAlreadyScanned) {
    encoder.encode(value, hasAlreadyScanned);
    save();
  }

  public void flush() {
    byte[] data = encoder.flush();
    if (data.length > 0) {
      try {
        Files.write(filePath, data, StandardOpenOption.APPEND);
      } catch (IOException e) {
        System.err.println("Error writing byte array to file: " + e.getMessage());
      }
    }
  }

  private void save() {
    try {
      Files.write(filePath, encoder.flush(), StandardOpenOption.APPEND);
    } catch (IOException e) {
      System.err.println("Error writing byte array to file: " + e.getMessage());
    }
  }

  public Value get() {
    return get(List.of());
  }

  public Value get(Value path) {
    return get(List.of(path));
  }

  public Value get(List<Value> path) {
    return newDecoder().decode(path, N2.Decoder.DecodeType.GET);
  }

  public JArray getKeys() {
    return getKeys(List.of());
  }

  public JArray getKeys(Value path) {
    return getKeys(List.of(path));
  }

  public JArray getKeys(List<Value> path) {
    return (JArray) newDecoder().decode(path, N2.Decoder.DecodeType.KEYS);
  }

  public boolean exists() {
    return exists(List.of());
  }

  public boolean exists(Value path) {
    return exists(List.of(path));
  }

  public boolean exists(List<Value> path) {
    return ((JBoolean) newDecoder().decode(path, N2.Decoder.DecodeType.EXISTS)).value;
  }

  public Type getType() {
    return getType(List.of());
  }

  public Type getType(Value path) {
    return getType(List.of(path));
  }

  public Type getType(List<Value> path) {
    return Type.valueOf(((JString) newDecoder().decode(path, N2.Decoder.DecodeType.TYPE)).value);
  }
}
