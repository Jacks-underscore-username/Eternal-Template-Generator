export {}
declare global {
  interface ObjectConstructor {
    entries<T extends object>(o: T): { [key in keyof T as string]: [key, T[key]] }[string][]

    // biome-ignore lint/suspicious/noExplicitAny: .
    fromEntries<T extends [PropertyKey, any][]>(entries: T): { [key in T[number][0]]: T[number][1] }
  }

  interface Object {
    map<T>(this: T, callback: (key: keyof T, value: T[keyof T]) => T[keyof T]): T
    toMapped<T, R>(this: T, callback: (key: keyof T, value: T[keyof T]) => R): { [key in keyof T]: R }
  }
}
