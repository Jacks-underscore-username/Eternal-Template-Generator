/** @import { Version, Versioned } from './types.d.js' */

export const query = (() => {
  /** @type {{ [key: string]: Promise<any> }} */
  const cache = {}
  let currentRequestCount = 0
  const maxRequestCount = 10
  /** @type {{ body: string, callback: (result: any) => void }[]} */
  const queue = []
  const tickQueue = async () => {
    if (currentRequestCount >= maxRequestCount) return

    currentRequestCount++

    const { body, callback } = queue[0]
    queue.splice(0, 1)

    const response = await fetch('http://localhost:8000/data', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json'
      },
      body
    })
    /** @type {{ command: string, result: any }} */
    const data = await response.json()
    currentRequestCount--
    callback(data.result)
    if (queue.length) tickQueue()
  }

  /**
   * @param {string} command
   * @param {string[]} path
   * @returns {Promise<any>}
   */
  return async (command, path) => {
    if (command === 'exists') {
      const key1 = JSON.stringify({ command: 'keys', path })
      if (cache[key1] !== undefined) return true
      const key2 = JSON.stringify({ command: 'type', path })
      if (cache[key2] !== undefined) return true
      const key3 = JSON.stringify({ command: 'get', path })
      if (cache[key3] !== undefined) return true
      const parentPath = path.slice(0, path.length - 1)
      const key4 = JSON.stringify({ command: 'keys', path: parentPath })
      if (cache[key4] !== undefined && (await cache[key4]).includes(JSON.parse(path[path.length - 1]))) return true
    }
    if (command === 'type') {
      const key1 = JSON.stringify({ command: 'keys', path })
      if (cache[key1] !== undefined) return 'OBJECT'
    }
    const body = JSON.stringify({ command, path })
    if (cache[body] === undefined) {
      const promise = new Promise(resolve => {
        queue.push({ body, callback: resolve })
        tickQueue()
      })
      cache[body] = promise
    }
    return cache[body]
  }
})()

/**
 * @abstract
 */
export class AbstractMetadata {
  /** @type {string} */
  name = ''
  isStatic = true
  isPublic = true

  /**
   * @abstract
   * @param {AbstractMetadata} _other
   * @returns {boolean}
   */
  equals(_other) {
    throw new Error('Abstract class method called')
  }

  /**
   * @abstract
   * @param {HTMLElement | string} [_title]
   * @returns {HTMLDivElement}
   */
  createElement(_title) {
    throw new Error('Abstract class method called')
  }

  getPrimitiveKeys() {
    const results = []
    for (const key of Object.keys(this)) {
      // @ts-expect-error
      if (typeof this[key] === 'boolean' || typeof this[key] === 'number' || typeof this[key] === 'string')
        results.push(key)
    }
    return results.sort()
  }
}

/**
 * @extends {AbstractMetadata}
 */
export class ClassMetadata extends AbstractMetadata {
  /**
   * @param {string} name
   * @param {string} superClass
   * @param {string[]} interfaces
   * @param {number} access
   * @param {boolean} isInterface
   * @param {boolean} isAbstract
   * @param {boolean} isEnum
   * @param {boolean} isAnnotation
   * @param {string} signature
   * @param {string} sourceFile
   * @param {FieldMetadata[]} fields
   * @param {MethodMetadata[]} methods
   * @param {InnerClassMetadata[]} innerClasses
   * @param {string[]} annotations
   */
  constructor(
    name,
    superClass,
    interfaces,
    access,
    isInterface,
    isAbstract,
    isEnum,
    isAnnotation,
    signature,
    sourceFile,
    fields,
    methods,
    innerClasses,
    annotations
  ) {
    super()
    this.name = name
    this.superClass = superClass
    this.interfaces = interfaces
    this.access = access
    this.isInterface = isInterface
    this.isAbstract = isAbstract
    this.isEnum = isEnum
    this.isAnnotation = isAnnotation
    this.signature = signature
    this.sourceFile = sourceFile
    this.fields = fields
    this.methods = methods
    this.innerClasses = innerClasses
    this.annotations = annotations
    this.isPublic = (access & 1) !== 0
    this.isPrivate = (access & 2) !== 0
    this.isProtected = (access & 4) !== 0
    this.isStatic = (access & 8) !== 0
    this.isFinal = (access & 16) !== 0
  }

  elementType = 'class'

  /**
   * @param {any} obj
   * @returns {ClassMetadata}
   */
  static fromJson = obj =>
    new ClassMetadata(
      obj.name,
      obj.superClass,
      obj.interfaces,
      obj.access,
      obj.isInterface,
      obj.isAbstract,
      obj.isEnum,
      obj.isAnnotation,
      obj.signature,
      obj.sourceFile,
      obj.fields.map((/** @type {any} */ field) => FieldMetadata.fromJson(field)) ?? [],
      obj.methods.map((/** @type {any} */ method) => MethodMetadata.fromJson(method)) ?? [],
      obj.innerClasses.map((/** @type {any} */ clazz) => InnerClassMetadata.fromJson(clazz)) ?? [],
      obj.annotations
    )

  /**
   * @param {AbstractMetadata} other
   * @returns {boolean}
   * @override
   */
  equals(other) {
    if (!(other instanceof ClassMetadata)) return false
    for (const key of /** @type {(keyof ClassMetadata)[]}*/ (this.getPrimitiveKeys()))
      if (other[key] !== this[key]) return false
    if (
      other.interfaces.length !== this.interfaces.length ||
      other.interfaces.some((face, index) => this.interfaces[index] !== face)
    )
      return false
    if (
      other.annotations.length !== this.annotations.length ||
      other.annotations.some((anno, index) => this.annotations[index] !== anno)
    )
      return false
    if (
      other.fields.length !== this.fields.length ||
      other.fields.some((field, index) => !this.fields[index].equals(field))
    )
      return false
    if (
      other.methods.length !== this.methods.length ||
      other.methods.some((method, index) => !this.methods[index].equals(method))
    )
      return false
    if (
      other.innerClasses.length !== this.innerClasses.length ||
      other.innerClasses.some((innerClass, index) => !this.innerClasses[index].equals(innerClass))
    )
      return false

    return true
  }

  /**
   * @override
   * @param {HTMLElement | string} [title]
   * @returns {HTMLDivElement}
   */
  createElement(title) {
    const wrapper = document.createElement('div')
    wrapper.classList.add('metadata-wrapper')
    if (title === undefined || typeof title === 'string') {
      const text = title ?? 'Class'
      title = document.createElement('div')
      title.textContent = text
    }
    title.addEventListener('click', () => wrapper.classList.toggle('open'))
    wrapper.append(title)
    title.classList.add('metadata-title')
    const contents = document.createElement('div')
    contents.classList.add('metadata-contents')
    wrapper.append(contents)
    for (const key of /** @type {(keyof ClassMetadata)[]}*/ (this.getPrimitiveKeys())) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      valueElement.textContent = JSON.stringify(this[key])
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    for (const key of /** @type {(keyof ClassMetadata)[]}*/ (['interfaces', 'annotations'])) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      valueElement.innerHTML = /** @type {string[]} */ (this[key]).join('<br>')
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    for (const key of /** @type {(keyof ClassMetadata)[]}*/ (['fields', 'methods', 'innerClasses'])) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      for (const entry of /** @type {AbstractMetadata[]} */ (this[key]))
        valueElement.append(entry.createElement(entry.name))
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    return wrapper
  }
}

export class MethodMetadata extends AbstractMetadata {
  /**
   * @param {string} name
   * @param {string} descriptor
   * @param {string} returnType
   * @param {string[]} parameterTypes
   * @param {string[]} exceptions
   * @param {number} access
   * @param {string[]} annotations
   */
  constructor(name, descriptor, returnType, parameterTypes, exceptions, access, annotations) {
    super()
    this.name = name
    this.descriptor = descriptor
    this.returnType = returnType
    this.parameterTypes = parameterTypes
    this.exceptions = exceptions
    this.access = access
    this.annotations = annotations
    this.isPublic = (access & 1) !== 0
    this.isPrivate = (access & 2) !== 0
    this.isProtected = (access & 4) !== 0
    this.isStatic = (access & 8) !== 0
    this.isFinal = (access & 16) !== 0
    this.isAbstract = (access & 1024) !== 0
    this.isSynchronized = (access & 32) !== 0
    this.isNative = (access & 256) !== 0
    this.isBridge = (access & 64) !== 0
    this.isSynthetic = (access & 4096) !== 0
  }

  elementType = 'method'

  /**
   * @param {any} obj
   * @returns {MethodMetadata}
   */
  static fromJson = obj =>
    new MethodMetadata(
      obj.name,
      obj.descriptor,
      obj.returnType,
      obj.parameterTypes,
      obj.exceptions,
      obj.access,
      obj.annotations
    )

  /**
   * @param {AbstractMetadata} other
   * @returns {boolean}
   * @override
   */
  equals(other) {
    if (!(other instanceof MethodMetadata)) return false
    for (const key of /** @type {(keyof MethodMetadata)[]}*/ (this.getPrimitiveKeys()))
      if (other[key] !== this[key]) return false
    if (
      other.parameterTypes.length !== this.parameterTypes.length ||
      other.parameterTypes.some((type, index) => this.parameterTypes[index] !== type)
    )
      return false
    if (
      other.exceptions.length !== this.exceptions.length ||
      other.exceptions.some((exception, index) => this.exceptions[index] !== exception)
    )
      return false
    if (
      other.annotations.length !== this.annotations.length ||
      other.annotations.some((anno, index) => this.annotations[index] !== anno)
    )
      return false

    return true
  }

  /**
   * @override
   * @param {HTMLElement | string} [title]
   * @returns {HTMLDivElement}
   */
  createElement(title) {
    const wrapper = document.createElement('div')
    if (title === undefined || typeof title === 'string') {
      const text = title ?? 'Method'
      title = document.createElement('div')
      title.textContent = text
    }
    wrapper.append(title)
    title.classList.add('metadata-title')
    title.addEventListener('click', () => wrapper.classList.toggle('open'))

    wrapper.classList.add('metadata-wrapper')
    const contents = document.createElement('div')
    contents.classList.add('metadata-contents')
    wrapper.append(contents)
    for (const key of /** @type {(keyof MethodMetadata)[]}*/ (this.getPrimitiveKeys())) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      valueElement.textContent = JSON.stringify(this[key])
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    for (const key of /** @type {(keyof MethodMetadata)[]}*/ (['parameterTypes', 'exceptions', 'annotations'])) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      valueElement.innerHTML = /** @type {string[]} */ (this[key]).join('<br>')
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    return wrapper
  }
}

export class FieldMetadata extends AbstractMetadata {
  /**
   * @param {string} name
   * @param {string} descriptor
   * @param {string} type
   * @param {number} access
   * @param {string[]} annotations
   */
  constructor(name, descriptor, type, access, annotations) {
    super()
    this.name = name
    this.descriptor = descriptor
    this.type = type
    this.access = access
    this.annotations = annotations
    this.isPublic = (access & 1) !== 0
    this.isPrivate = (access & 2) !== 0
    this.isProtected = (access & 4) !== 0
    this.isStatic = (access & 8) !== 0
    this.isFinal = (access & 16) !== 0
    this.isTransient = (access & 128) !== 0
    this.isVolatile = (access & 64) !== 0
    this.isSynthetic = (access & 4096) !== 0
  }
  elementType = 'field'

  /**
   * @param {any} obj
   * @returns {FieldMetadata}
   */
  static fromJson = obj => new FieldMetadata(obj.name, obj.descriptor, obj.type, obj.access, obj.annotations)

  /**
   * @param {AbstractMetadata} other
   * @returns {boolean}
   * @override
   */
  equals(other) {
    if (!(other instanceof FieldMetadata)) return false
    for (const key of /** @type {(keyof FieldMetadata)[]}*/ (this.getPrimitiveKeys()))
      if (other[key] !== this[key]) return false
    if (
      other.annotations.length !== this.annotations.length ||
      other.annotations.some((anno, index) => this.annotations[index] !== anno)
    )
      return false

    return true
  }

  /**
   * @override
   * @param {HTMLElement | string} [title]
   * @returns {HTMLDivElement}
   */
  createElement(title) {
    const wrapper = document.createElement('div')
    if (title === undefined || typeof title === 'string') {
      const text = title ?? 'Field'
      title = document.createElement('div')
      title.textContent = text
    }
    wrapper.append(title)
    title.classList.add('metadata-title')
    title.addEventListener('click', () => wrapper.classList.toggle('open'))

    wrapper.classList.add('metadata-wrapper')
    const contents = document.createElement('div')
    contents.classList.add('metadata-contents')
    wrapper.append(contents)
    for (const key of /** @type {(keyof FieldMetadata)[]}*/ (this.getPrimitiveKeys())) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      valueElement.textContent = JSON.stringify(this[key])
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    for (const key of /** @type {(keyof FieldMetadata)[]}*/ (['annotations'])) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      valueElement.innerHTML = /** @type {string[]} */ (this[key]).join('<br>')
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    return wrapper
  }
}

export class InnerClassMetadata extends AbstractMetadata {
  /**
   * @param {string} name
   * @param {string} outerName
   * @param {string} innerName
   * @param {number} access
   */
  constructor(name, outerName, innerName, access) {
    super()
    this.name = name
    this.outerName = outerName
    this.innerName = innerName
    this.access = access
    this.isPublic = (access & 1) !== 0
    this.isPrivate = (access & 2) !== 0
    this.isProtected = (access & 4) !== 0
    this.isStatic = (access & 8) !== 0
    this.isFinal = (access & 16) !== 0
  }

  elementType = 'inner class'

  /**
   * @param {any} obj
   * @returns {InnerClassMetadata}
   */
  static fromJson = obj => new InnerClassMetadata(obj.name, obj.outerName, obj.innerName, obj.access)

  /**
   * @param {AbstractMetadata} other
   * @returns {boolean}
   * @override
   */
  equals(other) {
    if (!(other instanceof InnerClassMetadata)) return false
    for (const key of /** @type {(keyof InnerClassMetadata)[]}*/ (this.getPrimitiveKeys()))
      if (other[key] !== this[key]) return false

    return true
  }

  /**
   * @override
   * @param {HTMLElement | string} [title]
   * @returns {HTMLDivElement}
   */
  createElement(title) {
    const wrapper = document.createElement('div')
    if (title === undefined || typeof title === 'string') {
      const text = title ?? 'Inner Class'
      title = document.createElement('div')
      title.textContent = text
    }
    wrapper.append(title)
    title.classList.add('metadata-title')
    title.addEventListener('click', () => wrapper.classList.toggle('open'))

    wrapper.classList.add('metadata-wrapper')
    const contents = document.createElement('div')
    contents.classList.add('metadata-contents')
    wrapper.append(contents)
    for (const key of /** @type {(keyof InnerClassMetadata)[]}*/ (this.getPrimitiveKeys())) {
      const pairWrapper = document.createElement('div')
      pairWrapper.classList.add('pair-wrapper')
      const keyElement = document.createElement('div')
      keyElement.classList.add('pair-key')
      const valueElement = document.createElement('div')
      valueElement.classList.add('pair-value')
      keyElement.textContent = `${key}:`
      valueElement.textContent = JSON.stringify(this[key])
      pairWrapper.append(keyElement)
      pairWrapper.append(valueElement)
      contents.append(pairWrapper)
    }
    return wrapper
  }
}

/**
 * @param {string} path
 * @returns {Promise<Versioned<ClassMetadata | undefined>>}
 */
export const getClassMetadata = async path => {
  return Object.fromEntries(
    await Promise.all(
      (await versions).map(async version => {
        const queryPath = [version, ...path.split('.')].map(part => JSON.stringify(part))
        if (!(await query('exists', queryPath))) return [version, undefined]
        return [version, ClassMetadata.fromJson(await query('get', queryPath))]
      })
    )
  )
}

/**
 * @param {string} path
 * @returns {Promise<Versioned<MethodMetadata | undefined>>}
 */
export const getMethodMetadata = async path => {
  const splitPath = path.split('.')
  const name = splitPath[splitPath.length - 1]
  splitPath.splice(splitPath.length - 1, 1, 'methods')
  return Object.fromEntries(
    await Promise.all(
      (await versions).map(async version => {
        const queryPath = [version, ...splitPath].map(part => JSON.stringify(part))
        if (!(await query('exists', queryPath))) return [version, undefined]
        /** @type {{ name: string }[]} */
        const methods = await query('get', queryPath)
        const match = methods.find(entry => entry.name === name)
        if (match === undefined) return [version, undefined]
        return [version, MethodMetadata.fromJson(match)]
      })
    )
  )
}

/**
 * @param {string} path
 * @returns {Promise<Versioned<FieldMetadata | undefined>>}
 */
export const getFieldMetadata = async path => {
  const splitPath = path.split('.')
  const name = splitPath[splitPath.length - 1]
  splitPath.splice(splitPath.length - 1, 1, 'fields')
  return Object.fromEntries(
    await Promise.all(
      (await versions).map(async version => {
        const queryPath = [version, ...splitPath].map(part => JSON.stringify(part))
        if (!(await query('exists', queryPath))) return [version, undefined]
        /** @type {{ name: string }[]} */
        const fields = await query('get', queryPath)
        const match = fields.find(entry => entry.name === name)
        if (match === undefined) return [version, undefined]
        return [version, FieldMetadata.fromJson(match)]
      })
    )
  )
}

/** @type {Promise<Version[]>} */
export const versions = query('keys', [])

/** @type {() => Promise<Versioned<undefined>>} */
export const emptyVersioned = async () => Object.fromEntries((await versions).map(version => [version, undefined]))

/**
 * @param {string[]} keySet
 * @returns {boolean}
 */
export const isKeysetFromClass = keySet =>
  [
    'name',
    'superClass',
    'interfaces',
    'access',
    'isInterface',
    'isAbstract',
    'isEnum',
    'isAnnotation',
    'signature',
    'sourceFile',
    'fields',
    'methods',
    'innerClasses',
    'annotations'
  ].every(key => keySet.includes(key)) && keySet.length === 14
