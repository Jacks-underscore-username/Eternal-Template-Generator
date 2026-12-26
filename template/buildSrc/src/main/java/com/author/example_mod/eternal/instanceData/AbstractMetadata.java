package com.author.example_mod.eternal.instanceData;

import com.author.example_mod.eternal.storageFormats.Jsonb;

public abstract class AbstractMetadata {
  abstract public Jsonb.Value toJson();
}
