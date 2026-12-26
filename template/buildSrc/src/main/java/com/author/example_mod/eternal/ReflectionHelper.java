package com.author.example_mod.eternal;

import kotlin.Pair;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * Checks if given classes exist.
 * CHECK CLASS [class]
 * Checks if given elements exist.
 * CHECK ElementType class [element]
 * Checks if given methods exist respecting params.
 * CHECK (ElementType extends method) class [element] (inputs: [class])
 * Finds all classes gotten from matching FindTypes in parent classes respecting params.
 * FIND [FindType] parent: [class] target [class] (inputs: [class])
 */

public class ReflectionHelper {

  private enum SearchType {
    CHECK,
    FIND
  }

  private enum FindType {
    INSTANCE_FIELD,
    STATIC_FIELD,
    INSTANCE_METHOD,
    STATIC_METHOD
  }

  private enum ElementType {
    CLASS,
    INSTANCE_FIELD,
    STATIC_FIELD,
    INSTANCE_METHOD,
    STATIC_METHOD
  }

  private static final List<String> results = new ArrayList<>();
  private static final List<String> errors = new ArrayList<>();

  public static void main(String[] rawArgs) {
    try {
      String rawArg = Arrays.stream(rawArgs).reduce((prev, arg) -> prev + arg).orElse("").trim();
      ArgList args = separateArgs(rawArg);

      SearchType searchType = SearchType.valueOf(args.at(0).string());

      /*
       * CHECK CLASS [class]
       * CHECK ElementType class [element]
       * CHECK <ElementType extends method> class [element] (inputs: [class])
       */
      if (searchType.equals(SearchType.CHECK)) {
        ElementType elementType = ElementType.valueOf(args.at(1).string());
        /*
         * CHECK CLASS [class]
         */
        if (elementType.equals(ElementType.CLASS)) {
          for (Arg arg : args.at(2).asList()) {
            Pair<Optional<Class<?>>, String> parentClass = getClass(arg.string());
            if (parentClass.getFirst().isPresent()) results.add(" * Class " + arg.string() + " exists.");
            else results.add(" * Class " + arg.string() + " does not exist.");
          }
        }
        /*
         * CHECK ElementType class [element]
         * CHECK <ElementType extends method> class [element] (inputs: [class])
         */
        else {
          Pair<Optional<Class<?>>, String> parentClass = getClass(args.at(2).string());
          List<Pair<Optional<Class<?>>, String>> paramTypes = new ArrayList<>();
          for (Arg className : args.atOr(4, new ArgList()).asList())
            paramTypes.add(getClass(className.string()));

          for (Arg arg : args.at(3).asList()) {
            if (elementType.equals(ElementType.INSTANCE_FIELD) || elementType.equals(ElementType.STATIC_FIELD))
              checkField(parentClass, arg.string(), elementType.equals(ElementType.STATIC_FIELD));
            else if (elementType.equals(ElementType.INSTANCE_METHOD) || elementType.equals(ElementType.STATIC_METHOD))
              checkMethod(parentClass, arg.string(), elementType.equals(ElementType.STATIC_METHOD), paramTypes);
            else
              results.add(" * Class " + arg.string() + (getClass(arg.string()).getFirst().isPresent() ? " exists." : " does not exist."));
          }
        }
      }
      /*
       * FIND [FindType] parent: [class] target: [class] (inputs: [class])
       */
      else {
        List<FindType> findTypes = args.at(1).asList().stream()
          .map(arg -> FindType.valueOf(arg.string())).toList();

        List<Pair<Optional<Class<?>>, String>> parentClasses = new ArrayList<>();
        for (Arg className : args.at(2).asList())
          parentClasses.add(getClass(className.string()));

        List<Pair<Optional<Class<?>>, String>> targetTypes = new ArrayList<>();
        for (Arg className : args.at(3).asList())
          targetTypes.add(getClass(className.string()));

        Set<Pair<Optional<Class<?>>, String>> validParamTypes = new HashSet<>();
        for (Arg className : args.atOr(4, new ArgList()).asList())
          validParamTypes.add(getClass(className.string()));

        for (FindType findType : findTypes)
          for (Pair<Optional<Class<?>>, String> parentClass : parentClasses)
            for (Pair<Optional<Class<?>>, String> targetType : targetTypes)
              switch (findType) {
                case INSTANCE_FIELD:
                  findFields(parentClass, targetType, false).forEach(field ->
                    results.add(" * Found instance field: " + parentClass.getFirst().orElseThrow().getName() + "#" + field.getName() + " (Type: " + field.getType().getName() + ")")
                  );
                  break;
                case STATIC_FIELD:
                  findFields(parentClass, targetType, true).forEach(field ->
                    results.add(" * Found static field: " + parentClass.getFirst().orElseThrow().getName() + "#" + field.getName() + " (Type: " + field.getType().getName() + ")")
                  );
                  break;
                case INSTANCE_METHOD:
                  findMethods(parentClass, targetType, false, validParamTypes).forEach(method ->
                    results.add(" * Found instance method: " + parentClass.getFirst().orElseThrow().getName() + "#" + method.getName() + formatParamTypes(method.getParameterTypes()) + " -> " + method.getReturnType().getName())
                  );
                  break;
                case STATIC_METHOD:
                  findMethods(parentClass, targetType, true, validParamTypes).forEach(method ->
                    results.add(" * Found static method: " + parentClass.getFirst().orElseThrow().getName() + "#" + method.getName() + formatParamTypes(method.getParameterTypes()) + " -> " + method.getReturnType().getName())
                  );
                  break;
              }
      }
    } catch (Exception exception) {
      errors.add(" * Failed with exception: " + exception.getMessage());
    }
    if (!results.isEmpty())
      for (String result : results)
        System.out.println(result);
    else
      for (String error : errors)
        System.out.println(error);
  }

  private interface Arg {
    String toString();

    String string() throws RuntimeException;

    List<Arg> asList();
  }

  private record ArgString(String string) implements Arg {
    private ArgString(String string) {
      this.string = string.trim();
    }

    @Override
    public @NotNull String toString() {
      return string;
    }

    @Override
    public List<Arg> asList() {
      List<Arg> list = new ArrayList<>();
      list.add(this);
      return list;
    }
  }

  private static class ArgList implements Arg {
    public ArgList() {
      items = new ArrayList<>();
    }

    public final ArrayList<Arg> items;

    public void add(Arg arg) {
      items.add(arg);
    }

    public Arg at(int index) {
      return items.get(index);
    }

    public Arg atOr(int index, Arg or) {
      return items.size() > index ? items.get(index) : or;
    }

    @Override
    public String toString() {
      if (items.isEmpty()) return "[]";
      return "[" + items.stream().map(Arg::toString).reduce((prev, item) -> prev + ", " + item).get() + "]";
    }

    @Override
    public String string() throws RuntimeException {
      throw new RuntimeException("Attempting to read ArgList as ArgString");
    }

    @Override
    public List<Arg> asList() {
      return items;
    }
  }

  private static ArgList separateArgs(String rawArg) {
    rawArg += " ";
    ArgList args = new ArgList();
    StringBuilder currentArg = new StringBuilder();
    int parenDepth = 0;
    for (String c : rawArg.split("")) {
      if (c.equals("("))
        parenDepth++;
      if (c.equals(" ") && parenDepth == 0) {
        String currentString = currentArg.toString();
        if (currentString.contains(" ")) args.add(separateArgs(currentString));
        else args.add(new ArgString(currentString));
        currentArg = new StringBuilder();
      } else if (parenDepth != 1 || (!c.equals("(") && !c.equals(")"))) currentArg.append(c);
      if (c.equals(")"))
        parenDepth--;
    }

    return args;
  }

  private static void checkField(Pair<Optional<Class<?>>, String> maybeTargetClass, String fieldName, boolean isStatic) {
    try {
      if (maybeTargetClass.getFirst().isEmpty()) {
        errors.add(" * Cannot check for " + (isStatic ? "static" : "instance") + " field " + fieldName + ", cannot find parent class " + maybeTargetClass.getSecond());
        return;
      }
      Class<?> targetClass = maybeTargetClass.getFirst().get();
      Field field = targetClass.getDeclaredField(fieldName);
      boolean realIsStatic = Modifier.isStatic(field.getModifiers());
      if (realIsStatic == isStatic)
        results.add(" * " + (isStatic ? "Static" : "Instance") + " field '" + fieldName + "' exists.");
      else
        results.add(" * " + (isStatic ? "Static" : "Instance") + " field '" + fieldName + "' does not exist (found " + (realIsStatic ? "static" : "instance") + " field with same name).");
    } catch (NoSuchFieldException e) {
      results.add(" * " + (isStatic ? "Static" : "Instance") + " field '" + fieldName + "' does not exist.");
    }
  }

  private static void checkMethod(Pair<Optional<Class<?>>, String> maybeTargetClass, String methodName, boolean isStatic, List<Pair<Optional<Class<?>>, String>> paramTypes) {
    Method foundMethod = null;

    if (maybeTargetClass.getFirst().isEmpty()) {
      errors.add(" * Cannot check for " + (isStatic ? "static" : "instance") + " method " + methodName + ", cannot find parent class " + maybeTargetClass.getSecond());
      return;
    }

    Class<?> targetClass = maybeTargetClass.getFirst().get();

    if (!paramTypes.isEmpty()) {
      try {
        Method method = targetClass.getDeclaredMethod(methodName, paramTypes.stream().filter(type -> type.getFirst().isPresent()).map(type -> type.getFirst().get()).toArray(Class<?>[]::new));
        if (Modifier.isStatic(method.getModifiers()) == isStatic)
          foundMethod = method;
      } catch (NoSuchMethodException ignored) {
      }
    } else
      for (Method method : targetClass.getDeclaredMethods()) {
        if (method.getName().equals(methodName) && (Modifier.isStatic(method.getModifiers()) == isStatic)) {
          foundMethod = method;
          break;
        }
      }

    if (foundMethod != null)
      results.add(" * " + (isStatic ? "Static" : "Instance") + " method '" + targetClass + "#" + methodName + "(" + formatParamTypes(foundMethod.getParameterTypes()) + ")' exists.");
    else
      results.add(" * " + (isStatic ? "Static" : "Instance") + " method '" + targetClass + "#" + methodName + "(" + formatParamTypes(paramTypes) + ")' does not exist.");
  }

  private static List<Field> findFields(Pair<Optional<Class<?>>, String> maybeParentClass, Pair<Optional<Class<?>>, String> maybeTargetType, boolean isStatic) {
    if (maybeParentClass.getFirst().isEmpty()) {
      errors.add(" * Cannot find any " + (isStatic ? "static" : "instance") + " fields, cannot find parent class " + maybeParentClass.getSecond());
      return new ArrayList<>();
    }

    Class<?> parentClass = maybeParentClass.getFirst().get();

    if (maybeTargetType.getFirst().isEmpty()) {
      errors.add(" * Cannot find any " + (isStatic ? "static" : "instance") + " fields in " + parentClass.getName() + ", cannot find target class " + maybeTargetType.getSecond());
      return new ArrayList<>();
    }

    Class<?> targetType = maybeTargetType.getFirst().get();

    List<Field> foundFields = new ArrayList<>();
    for (Field field : parentClass.getDeclaredFields())
      if (Modifier.isStatic(field.getModifiers()) == isStatic && targetType.isAssignableFrom(field.getType()))
        foundFields.add(field);

    if (foundFields.isEmpty())
      errors.add(" * Cannot find any " + (isStatic ? "static" : "instance") + " fields in " + parentClass.getName() + " that return " + targetType.getName());
    return foundFields;
  }

  private static List<Method> findMethods(Pair<Optional<Class<?>>, String> maybeParentClass, Pair<Optional<Class<?>>, String> maybeTargetType, boolean isStatic, Set<Pair<Optional<Class<?>>, String>> paramTypes) {
    if (maybeParentClass.getFirst().isEmpty()) {
      errors.add(" * Cannot find any " + (isStatic ? "static" : "instance") + " methods, cannot find parent class " + maybeParentClass.getSecond());
      return new ArrayList<>();
    }

    Class<?> parentClass = maybeParentClass.getFirst().get();

    if (maybeTargetType.getFirst().isEmpty()) {
      errors.add(" * Cannot find any " + (isStatic ? "static" : "instance") + " methods in " + parentClass.getName() + ", cannot find target class " + maybeTargetType.getSecond());
      return new ArrayList<>();
    }

    Class<?> targetType = maybeTargetType.getFirst().get();

    List<Method> foundMethods = new ArrayList<>();
    for (Method method : parentClass.getDeclaredMethods())
      if (Modifier.isStatic(method.getModifiers()) == isStatic) {
        boolean returnTypeMatches = targetType.isAssignableFrom(method.getReturnType());
        boolean paramTypesMatch = true;
        if (!paramTypes.isEmpty()) {
          for (Class<?> actualParamType : method.getParameterTypes()) {
            boolean foundMatchForActualParam = false;
            for (Pair<Optional<Class<?>>, String> possibleType : paramTypes) {
              if (possibleType.getFirst().isPresent() && possibleType.getFirst().get().isAssignableFrom(actualParamType)) {
                foundMatchForActualParam = true;
                break;
              }
            }
            if (!foundMatchForActualParam) {
              paramTypesMatch = false;
              break;
            }
          }
        }
        if (returnTypeMatches && paramTypesMatch)
          foundMethods.add(method);
      }
    if (foundMethods.isEmpty())
      errors.add(" * Cannot find any " + (isStatic ? "static" : "instance") + " methods in " + parentClass.getName() + " that return " + targetType.getName());
    return foundMethods;
  }

  private static Pair<Optional<Class<?>>, String> getClass(String className) {
    try {
      return switch (className) {
        case "boolean", "Boolean" -> new Pair<>(Optional.of(boolean.class), className);
        case "byte", "Byte" -> new Pair<>(Optional.of(byte.class), className);
        case "short", "Short" -> new Pair<>(Optional.of(short.class), className);
        case "int", "Int" -> new Pair<>(Optional.of(int.class), className);
        case "long", "Long" -> new Pair<>(Optional.of(long.class), className);
        case "float", "Float" -> new Pair<>(Optional.of(float.class), className);
        case "double", "Double" -> new Pair<>(Optional.of(double.class), className);
        case "char", "Char" -> new Pair<>(Optional.of(char.class), className);
        case "string", "String" -> new Pair<>(Optional.of(String.class), className);
        case "void", "Void" -> new Pair<>(Optional.of(void.class), className);
        default -> new Pair<>(Optional.of(Class.forName(className, false, ReflectionHelper.class.getClassLoader())), className);
      };
    } catch (ClassNotFoundException e) {
      if (className.contains(".")) {
        String firstPart = className.substring(0, className.lastIndexOf("."));
        String secondPart = className.substring(className.lastIndexOf(".") + 1);
        Pair<Optional<Class<?>>, String> parentClass = getClass(firstPart);
        if (parentClass.getFirst().isPresent()) {
          Class<?>[] parentClasses = parentClass.getFirst().get().getDeclaredClasses();
          for (Class<?> clazz : parentClasses)
            if (clazz.getName().equals(firstPart + "$" + secondPart))
              return new Pair<>(Optional.of(clazz), className);
        }
      }
      return new Pair<>(Optional.empty(), className);
    }
  }

  private static String formatParamTypes(List<Pair<Optional<Class<?>>, String>> paramTypes) {
    if (paramTypes.isEmpty()) return "()";
    return "(" + paramTypes.stream()
      .map(type -> type.getFirst().isPresent() ? type.getFirst().get().getName() : type.getSecond())
      .reduce("", (prev, name) -> prev.isEmpty() ? name : prev + ", " + name) + ")";
  }

  private static String formatParamTypes(Class<?>[] paramTypes) {
    if (paramTypes.length == 0) return "()";
    return "(" + Arrays.stream(paramTypes).map(Class::getName).reduce("", (prev, name) -> prev.isEmpty() ? name : prev + ", " + name) + ")";
  }
}
