package com.author.example_mod.eternal.instanceData;

import com.author.example_mod.eternal.storageFormats.Jsonb.*;
import org.objectweb.asm.Opcodes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class FieldMetadata extends AbstractMetadata {
  private static final JString K_NAME = new JString("name");
  private static final JString K_DESCRIPTOR = new JString("descriptor");
  private static final JString K_TYPE = new JString("type");
  private static final JString K_ACCESS = new JString("access");
  private static final JString K_ANNOTATIONS = new JString("annotations");

  public String name;
  public String descriptor;
  public String type;
  public int access;
  public Object value; // For constant values
  public List<String> annotations = new ArrayList<>();

  public boolean isPublic() {
    return (access & Opcodes.ACC_PUBLIC) != 0;
  }

  public boolean isPrivate() {
    return (access & Opcodes.ACC_PRIVATE) != 0;
  }

  public boolean isProtected() {
    return (access & Opcodes.ACC_PROTECTED) != 0;
  }

  public boolean isStatic() {
    return (access & Opcodes.ACC_STATIC) != 0;
  }

  public boolean isFinal() {
    return (access & Opcodes.ACC_FINAL) != 0;
  }

  public boolean isTransient() {
    return (access & Opcodes.ACC_TRANSIENT) != 0;
  }

  public boolean isVolatile() {
    return (access & Opcodes.ACC_VOLATILE) != 0;
  }

  public boolean isSynthetic() {
    return (access & Opcodes.ACC_SYNTHETIC) != 0;
  }

  @Override
  public JObject toJson() {
    HashMap<Value, Value> map = new HashMap<>();
    map.put(K_NAME, new JString(this.name));
    map.put(K_DESCRIPTOR, new JString(this.descriptor));
    map.put(K_TYPE, new JString(this.type));
    map.put(K_ACCESS, new JNumber(String.valueOf(this.access)));
    map.put(K_ANNOTATIONS, new JArray(this.annotations.stream().map(item -> (Value) new JString(item)).toList()));
    return new JObject(map);
  }

  public static FieldMetadata fromJson(JObject object) {
    FieldMetadata instance = new FieldMetadata();
    instance.name = object.get("name", JString.class).value;
    instance.descriptor = object.get("descriptor", JString.class).value;
    instance.type = object.get("type", JString.class).value;
    instance.access = object.get("access", JNumber.class).getInt();
    instance.annotations = object.get("annotations", JArray.class).values.stream().map(anno -> ((JString) anno).value).toList();
    return instance;
  }
}
