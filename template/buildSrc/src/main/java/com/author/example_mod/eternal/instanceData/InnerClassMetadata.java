package com.author.example_mod.eternal.instanceData;

import com.author.example_mod.eternal.storageFormats.Jsonb.*;
import org.objectweb.asm.Opcodes;

import java.util.HashMap;

public class InnerClassMetadata extends AbstractMetadata {
  private static final JString K_NAME = new JString("name");
  private static final JString K_OUTER_NAME = new JString("outerName");
  private static final JString K_INNER_NAME = new JString("innerName");
  private static final JString K_ACCESS = new JString("access");

  public String name;
  public String outerName;
  public String innerName;
  public int access;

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

  @Override
  public JObject toJson() {
    HashMap<Value, Value> map = new HashMap<>();
    map.put(K_NAME, new JString(this.name));
    map.put(K_OUTER_NAME, JString.ofNullable(this.outerName));
    map.put(K_INNER_NAME, JString.ofNullable(this.innerName));
    map.put(K_ACCESS, new JNumber(String.valueOf(this.access)));
    return new JObject(map);
  }

  public static InnerClassMetadata fromJson(JObject object) {
    InnerClassMetadata instance = new InnerClassMetadata();
    instance.name = object.get("name", JString.class).value;
    instance.outerName = object.get("outerName", JString.class).value;
    instance.innerName = object.get("innerName", JString.class).value;
    instance.access = object.get("access", JNumber.class).getInt();
    return instance;
  }
}
