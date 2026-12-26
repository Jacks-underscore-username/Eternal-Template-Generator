package com.author.example_mod.eternal.storageFormats;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.Arrays;

public class FileWrapper {
  public FileWrapper(byte[] value) {
    this.value = value;
    this.file = null;
  }

  public FileWrapper(Path path) {
    try {
      this.value = null;
      this.file = new RandomAccessFile(path.toFile(), "r");
    } catch (IOException e) {
      throw new RuntimeException(e.getMessage());
    }
  }

  private final byte[] value;
  private final RandomAccessFile file;


  public byte[] slice(long start) {
    return slice(start, length());
  }

  public byte[] slice(long start, long end) {
    if (start < 0)
      throw new RuntimeException("Cannot slice before 0 (" + start + ")");
    if (start >= length())
      throw new RuntimeException("Slice start is out of bounds (" + start + " for length " + length() + ")");
    if (end > length())
      throw new RuntimeException("Slice end is out of bounds (" + end + " for length " + length() + ")");
    if (start >= end)
      throw new RuntimeException("Start (" + start + ") must be less than end (" + end + ")");
    try {
      if (value != null) return Arrays.copyOfRange(value, (int) start, (int) end);
      file.seek(start);
      byte[] buffer = new byte[Math.toIntExact(end - start)];
      file.read(buffer);
      return buffer;
    } catch (IOException e) {
      throw new RuntimeException(e.toString());
    }
  }

  public byte get(long index) {
    return slice(index, index + 1)[0];
  }

  public long length() {
    try {
      return value != null ? value.length : file.length();
    } catch (IOException e) {
      throw new RuntimeException(e.toString());
    }
  }
}
