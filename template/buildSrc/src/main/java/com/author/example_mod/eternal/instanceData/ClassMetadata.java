package com.author.example_mod.eternal.instanceData;

import com.author.example_mod.eternal.storageFormats.Jsonb.*;
import org.objectweb.asm.Opcodes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class ClassMetadata extends AbstractMetadata {
  private static final JString K_NAME = new JString("name");
  private static final JString K_SUPER_CLASS = new JString("superClass");
  private static final JString K_INTERFACES = new JString("interfaces");
  private static final JString K_ACCESS = new JString("access");
  private static final JString K_IS_INTERFACE = new JString("isInterface");
  private static final JString K_IS_ABSTRACT = new JString("isAbstract");
  private static final JString K_IS_ENUM = new JString("isEnum");
  private static final JString K_IS_ANNOTATION = new JString("isAnnotation");
  private static final JString K_SIGNATURE = new JString("signature");
  private static final JString K_SOURCE_FILE = new JString("sourceFile");
  private static final JString K_FIELDS = new JString("fields");
  private static final JString K_METHODS = new JString("methods");
  private static final JString K_INNER_CLASSES = new JString("innerClasses");
  private static final JString K_ANNOTATIONS = new JString("annotations");

  private static final JBoolean TRUE = new JBoolean(true);
  private static final JBoolean FALSE = new JBoolean(false);

  public String name;
  public String superClass;
  public List<String> interfaces = new ArrayList<>();
  public int access;
  public boolean isInterface;
  public boolean isAbstract;
  public boolean isEnum;
  public boolean isAnnotation;
  public String signature;
  public String sourceFile;

  public List<FieldMetadata> fields = new ArrayList<>();
  public List<MethodMetadata> methods = new ArrayList<>();
  public List<InnerClassMetadata> innerClasses = new ArrayList<>();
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

  public JObject toJson() {
    HashMap<Value, Value> map = new HashMap<>();
    map.put(K_NAME, JString.ofNullable(this.name));
    map.put(K_SUPER_CLASS, JString.ofNullable(this.superClass));
    map.put(K_INTERFACES, new JArray(this.interfaces.stream().map(item -> (Value) new JString(item)).toList()));
    map.put(K_ACCESS, new JNumber(String.valueOf(this.access)));
    map.put(K_IS_INTERFACE, this.isInterface ? TRUE : FALSE);
    map.put(K_IS_ABSTRACT, this.isAbstract ? TRUE : FALSE);
    map.put(K_IS_ENUM, this.isEnum ? TRUE : FALSE);
    map.put(K_IS_ANNOTATION, this.isAnnotation ? TRUE : FALSE);
    map.put(K_SIGNATURE, JString.ofNullable(this.signature));
    map.put(K_SOURCE_FILE, JString.ofNullable(this.sourceFile));
    map.put(K_FIELDS, new JArray(this.fields.stream().map(AbstractMetadata::toJson).toList()));
    map.put(K_METHODS, new JArray(this.methods.stream().map(AbstractMetadata::toJson).toList()));
    map.put(K_INNER_CLASSES, new JArray(this.innerClasses.stream().map(AbstractMetadata::toJson).toList()));
    map.put(K_ANNOTATIONS, new JArray(this.annotations.stream().map(item -> (Value) new JString(item)).toList()));
    return new JObject(map);
  }

  public static ClassMetadata fromJson(JObject object) {
    ClassMetadata instance = new ClassMetadata();
    instance.name = object.get("name", JString.class).value;
    instance.superClass = object.get("superClass", JString.class).value;
    instance.interfaces = object.get("interfaces", JArray.class).values.stream().map(inter -> ((JString) inter).value).toList();
    instance.access = object.get("access", JNumber.class).getInt();
    instance.isInterface = object.get("isInterface", JBoolean.class).value;
    instance.isAbstract = object.get("isAbstract", JBoolean.class).value;
    instance.isEnum = object.get("isEnum", JBoolean.class).value;
    instance.isAnnotation = object.get("isAnnotation", JBoolean.class).value;
    instance.signature = object.get("signature", JString.class).value;
    instance.sourceFile = object.get("sourceFile", JString.class).value;
    instance.fields = object.get("fields", JArray.class).values.stream().map(field -> FieldMetadata.fromJson((JObject) field)).toList();
    instance.methods = object.get("methods", JArray.class).values.stream().map(method -> MethodMetadata.fromJson((JObject) method)).toList();
    instance.innerClasses = object.get("innerClasses", JArray.class).values.stream().map(innerClass -> InnerClassMetadata.fromJson((JObject) innerClass)).toList();
    instance.annotations = object.get("annotations", JArray.class).values.stream().map(anno -> ((JString) anno).value).toList();
    return instance;
  }
}
