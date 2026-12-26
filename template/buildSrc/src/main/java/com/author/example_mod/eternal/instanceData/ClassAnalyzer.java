package com.author.example_mod.eternal.instanceData;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.io.InputStream;

public class ClassAnalyzer {
  public static ClassMetadata analyzeClass(byte[] classData) {
    ClassNode classNode = new ClassNode();
    ClassReader classReader = new ClassReader(classData);
    classReader.accept(classNode, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

    return convertToMetadata(classNode);
  }

  public static ClassMetadata analyzeClass(InputStream classStream) throws IOException {
    return analyzeClass(classStream.readAllBytes());
  }

  private static ClassMetadata convertToMetadata(ClassNode classNode) {
    ClassMetadata metadata = new ClassMetadata();

    metadata.name = classNode.name.replace("/", ".");
    metadata.superClass = classNode.superName != null ? classNode.superName.replace("/", ".") : null;
    metadata.access = classNode.access;
    metadata.isInterface = (classNode.access & Opcodes.ACC_INTERFACE) != 0;
    metadata.isAbstract = (classNode.access & Opcodes.ACC_ABSTRACT) != 0;
    metadata.isEnum = (classNode.access & Opcodes.ACC_ENUM) != 0;
    metadata.isAnnotation = (classNode.access & Opcodes.ACC_ANNOTATION) != 0;
    metadata.signature = classNode.signature;
    metadata.sourceFile = classNode.sourceFile;

    for (String inter : classNode.interfaces)
      metadata.interfaces.add(inter.replace("/", "."));

    for (FieldNode field : classNode.fields) {
      FieldMetadata fieldMeta = new FieldMetadata();
      fieldMeta.name = field.name;
      fieldMeta.descriptor = field.desc;
      fieldMeta.type = Type.getType(field.desc).getClassName();
      fieldMeta.access = field.access;
      fieldMeta.value = field.value;

      if (field.visibleAnnotations != null)
        for (AnnotationNode annotation : field.visibleAnnotations)
          fieldMeta.annotations.add(annotation.desc.replace("/", "."));

      if (field.invisibleAnnotations != null)
        for (AnnotationNode annotation : field.invisibleAnnotations)
          fieldMeta.annotations.add(annotation.desc.replace("/", "."));

      metadata.fields.add(fieldMeta);
    }

    for (MethodNode method : classNode.methods) {
      MethodMetadata methodMeta = new MethodMetadata();
      methodMeta.name = method.name;
      methodMeta.descriptor = method.desc;
      methodMeta.access = method.access;

      Type methodType = Type.getMethodType(method.desc);
      methodMeta.returnType = methodType.getReturnType().getClassName();

      for (Type paramType : methodType.getArgumentTypes())
        methodMeta.parameterTypes.add(paramType.getClassName());

      if (method.exceptions != null)
        for (String exception : method.exceptions)
          methodMeta.exceptions.add(exception.replace("/", "."));


      if (method.visibleAnnotations != null)
        for (AnnotationNode annotation : method.visibleAnnotations)
          methodMeta.annotations.add(annotation.desc.replace("/", "."));

      if (method.invisibleAnnotations != null)
        for (AnnotationNode annotation : method.invisibleAnnotations)
          methodMeta.annotations.add(annotation.desc.replace("/", "."));

      metadata.methods.add(methodMeta);
    }

    if (classNode.innerClasses != null) {
      for (InnerClassNode innerClass : classNode.innerClasses) {
        InnerClassMetadata innerMeta = new InnerClassMetadata();
        innerMeta.name = innerClass.name != null ? innerClass.name.replace("/", ".") : null;
        innerMeta.outerName = innerClass.outerName != null ? innerClass.outerName.replace("/", ".") : null;
        innerMeta.innerName = innerClass.innerName;
        innerMeta.access = innerClass.access;
        metadata.innerClasses.add(innerMeta);
      }
    }

    if (classNode.visibleAnnotations != null)
      for (AnnotationNode annotation : classNode.visibleAnnotations)
        metadata.annotations.add(annotation.desc.replace("/", "."));

    if (classNode.invisibleAnnotations != null)
      for (AnnotationNode annotation : classNode.invisibleAnnotations)
        metadata.annotations.add(annotation.desc.replace("/", "."));
    return metadata;
  }
}
