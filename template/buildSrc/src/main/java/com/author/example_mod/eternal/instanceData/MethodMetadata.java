package com.author.example_mod.eternal.instanceData;

import com.author.example_mod.eternal.storageFormats.Jsonb.*;
import org.objectweb.asm.Opcodes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class MethodMetadata extends AbstractMetadata {
  private static final JString K_NAME = new JString("name");
  private static final JString K_DESCRIPTOR = new JString("descriptor");
  private static final JString K_RETURN_TYPE = new JString("returnType");
  private static final JString K_PARAMETER_TYPES = new JString("parameterTypes");
  private static final JString K_EXCEPTIONS = new JString("exceptions");
  private static final JString K_ACCESS = new JString("access");
  private static final JString K_ANNOTATIONS = new JString("annotations");

  public String name;
  public String descriptor;
  public String returnType;
  public List<String> parameterTypes = new ArrayList<>();
  public List<String> exceptions = new ArrayList<>();
  public int access;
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

  public boolean isAbstract() {
    return (access & Opcodes.ACC_ABSTRACT) != 0;
  }

  public boolean isSynchronized() {
    return (access & Opcodes.ACC_SYNCHRONIZED) != 0;
  }

  public boolean isNative() {
    return (access & Opcodes.ACC_NATIVE) != 0;
  }

  public boolean isBridge() {
    return (access & Opcodes.ACC_BRIDGE) != 0;
  }

  public boolean isSynthetic() {
    return (access & Opcodes.ACC_SYNTHETIC) != 0;
  }

  @Override
  public JObject toJson() {
    HashMap<Value, Value> map = new HashMap<>();
    map.put(K_NAME, new JString(this.name));
    map.put(K_DESCRIPTOR, new JString(this.descriptor));
    map.put(K_RETURN_TYPE, new JString(this.returnType));
    map.put(K_PARAMETER_TYPES, new JArray(this.parameterTypes.stream().map(item -> (Value) new JString(item)).toList()));
    map.put(K_EXCEPTIONS, new JArray(this.exceptions.stream().map(item -> (Value) new JString(item)).toList()));
    map.put(K_ACCESS, new JNumber(String.valueOf(this.access)));
    map.put(K_ANNOTATIONS, new JArray(this.annotations.stream().map(item -> (Value) new JString(item)).toList()));
    return new JObject(map);
  }

  public static MethodMetadata fromJson(JObject object) {
    MethodMetadata instance = new MethodMetadata();
    instance.name = object.get("name", JString.class).value;
    instance.descriptor = object.get("descriptor", JString.class).value;
    instance.returnType = object.get("returnType", JString.class).value;
    instance.parameterTypes = object.get("parameterTypes", JArray.class).values.stream().map(anno -> ((JString) anno).value).toList();
    instance.exceptions = object.get("exceptions", JArray.class).values.stream().map(anno -> ((JString) anno).value).toList();
    instance.access = object.get("access", JNumber.class).getInt();
    instance.annotations = object.get("annotations", JArray.class).values.stream().map(anno -> ((JString) anno).value).toList();
    return instance;
  }
}
