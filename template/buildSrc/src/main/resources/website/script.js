{
  const themeToggle = /** @type {HTMLDivElement} */ (document.getElementById('theme_toggle'))
  const lightThemeIcon = /** @type {HTMLElement} */ (document.getElementById('theme_light'))
  const darkThemeIcon = /** @type {HTMLElement} */ (document.getElementById('theme_dark'))
  const oledThemeIcon = /** @type {HTMLElement} */ (document.getElementById('theme_oled'))

  let theme = Number.parseInt(localStorage.getItem('theme') ?? '1', 10)

  const icons = [oledThemeIcon, darkThemeIcon, lightThemeIcon]

  const applyTheme = () => {
    for (let index = 0; index < 3; index++) icons[index]?.classList.toggle('selected', theme === index)
    document.documentElement.style.setProperty('--theme-id', `${theme}`)
  }

  themeToggle.addEventListener('click', () => {
    theme = (theme + 1) % 3
    localStorage.setItem('theme', `${theme}`)
    applyTheme()
  })
  applyTheme()
}

/** @import { Version, Versioned } from './types.d.js' */

import {
  AbstractMetadata,
  ClassMetadata,
  emptyVersioned,
  FieldMetadata,
  getClassMetadata,
  getFieldMetadata,
  getMethodMetadata,
  isKeysetFromClass,
  MethodMetadata,
  query,
  versions
} from './api.js'
// biome-ignore lint/correctness/noUnusedImports: To import the global object changing code.
import {} from './types.d.js'

const createJavaSelector = (() => {
  /** @type {{ [key: string]: Promise<string[]> }} */
  const knownKeys = {}
  /** @type {{ [key: string]: Promise<string[]> }} */
  const knownMethods = {}
  /** @type {{ [key: string]: Promise<string[]> }} */
  const knownFields = {}
  /** @type {Set<string>} */
  const knownClassKeys = new Set()
  /** @type {Set<string>} */
  const knownMethodKeys = new Set()
  /** @type {Set<string>} */
  const knownFieldKeys = new Set()
  versions.then(versions => versions.map(i => i.split('-')))
  /** @type {Promise<string[]>} */
  const rootKeys = versions.then(versions =>
    Promise.all(versions.map(version => query('keys', [JSON.stringify(version)]))).then(results => [
      ...new Set(results.flat())
    ])
  )

  /**
   * @param {string} id
   * @param {'class' | 'method' | 'field' | 'any'} mode
   * @param {string} [suggestion]
   * @returns {{ path: string, type: 'loading' | 'unknown' | 'class' | 'method' | 'field' | 'path' | 'invalid', addCallback: (callback: (path: string, type: 'loading' | 'unknown' | 'class' | 'method' | 'field' | 'path' | 'invalid') => void) => void}}
   */
  return (id, mode, suggestion) => {
    const wrapperElement = /** @type {HTMLDivElement} */ (document.getElementById(id))
    if (!wrapperElement) throw new Error(`Cannot find element with id ${id}`)
    const statusElement = /** @type {HTMLDivElement} */ (
      wrapperElement.getElementsByClassName('java_selector_status')[0]
    )
    if (!statusElement) throw new Error('Missing input element for java selector')
    const inputElement = /** @type {HTMLInputElement} */ (
      wrapperElement.getElementsByClassName('java_selector_input')[0]
    )
    if (!inputElement) throw new Error('Missing input element for java selector')
    const promptElement = /** @type {HTMLDivElement} */ (
      wrapperElement.getElementsByClassName('java_selector_prompt')[0]
    )
    if (!inputElement) throw new Error('Missing prompt element for java selector')

    inputElement.addEventListener('input', () => update())

    let classPathPromptOffset = 0
    /** @type {string[]} */
    let classPathPrompts = []
    wrapperElement.addEventListener('click', () => inputElement.select())
    wrapperElement.addEventListener('keydown', event => {
      const prompt = classPathPrompts[classPathPromptOffset % classPathPrompts.length]
      if (event.key === 'Tab') {
        event.preventDefault()
        if (prompt) inputElement.value += prompt
      }
      if (event.key === 'ArrowUp') {
        event.preventDefault()
        classPathPromptOffset = (classPathPromptOffset - 1 + classPathPrompts.length) % classPathPrompts.length
      }
      if (event.key === 'ArrowDown') {
        event.preventDefault()
        classPathPromptOffset = (classPathPromptOffset + 1) % classPathPrompts.length
      }
      if (event.key === 'ArrowRight') {
        if (prompt) inputElement.value += prompt[0]
      }
      if (event.key === 'ArrowLeft') {
        event.preventDefault()
        if (inputElement.value.length) inputElement.value = inputElement.value.slice(0, inputElement.value.length - 1)
      }
      update()
    })

    /** @type {((path: string, type: 'loading' | 'unknown' | 'class' | 'method' | 'field' | 'path' | 'invalid') => void)[]} */
    const callbacks = []

    /** @type {'loading' | 'unknown' | 'class' | 'method' | 'field' | 'path' | 'invalid'} */
    let status = 'loading'

    const update = async () => {
      statusElement.textContent = '[LOADING]'

      const raw = inputElement.value
      const parts = raw.split('.')
      let invalid = false
      let validKeys = await rootKeys
      let cacheKey = ''
      let partIndex = 0
      let endsWithValidKey = false
      classPathPrompts = []
      promptElement.textContent = ''
      for (const part of parts) {
        endsWithValidKey = validKeys.includes(part)
        if (
          !validKeys.includes(part) &&
          !(validKeys.some(key => key.length > part.length && key.startsWith(part)) && partIndex === parts.length - 1)
        ) {
          invalid = true
          break
        }
        partIndex++
        if (cacheKey.length) cacheKey += '.'
        cacheKey += part
        if (validKeys.includes(part)) {
          if (knownKeys[cacheKey] === undefined)
            knownKeys[cacheKey] = versions.then(versions =>
              Promise.all(
                versions.map(async version => {
                  const path = [version, ...cacheKey.split('.')].map(part => JSON.stringify(part))
                  const exists = await query('exists', path)
                  if (!exists) return []
                  const type = await query('type', path)
                  if (type !== 'OBJECT') return []
                  /** @type {string[]} */
                  const keys = await query('keys', path)
                  if (isKeysetFromClass(keys)) {
                    knownClassKeys.add(cacheKey)
                    if (mode === 'class') return []

                    if (knownMethods[cacheKey] === undefined && (mode === 'method' || mode === 'any'))
                      knownMethods[cacheKey] = Promise.all(
                        versions.map(async version => {
                          const path = [version, ...cacheKey.split('.'), 'methods'].map(part => JSON.stringify(part))
                          const exists = await query('exists', path)
                          if (!exists) return []
                          return await query('get', path).then(entries =>
                            entries.map(/** @type {(entry: { name: string }) => string} */ entry => entry.name)
                          )
                        })
                      ).then(results => {
                        results = [...new Set(results.flat())]
                        for (const result of results) knownMethodKeys.add(`${cacheKey}.${result}`)
                        return results
                      })

                    if (knownFields[cacheKey] === undefined && (mode === 'field' || mode === 'any'))
                      knownFields[cacheKey] = Promise.all(
                        versions.map(async version => {
                          const path = [version, ...cacheKey.split('.'), 'fields'].map(part => JSON.stringify(part))
                          const exists = await query('exists', path)
                          if (!exists) return []
                          return await query('get', path).then(entries =>
                            entries.map(/** @type {(entry: { name: string }) => string} */ entry => entry.name)
                          )
                        })
                      ).then(results => {
                        results = [...new Set(results.flat())]
                        for (const result of results) knownFieldKeys.add(`${cacheKey}.${result}`)
                        return results
                      })

                    if (mode === 'method') return await knownMethods[cacheKey]
                    if (mode === 'field') return await knownFields[cacheKey]
                    if (mode === 'any') return [...(await knownMethods[cacheKey]), ...(await knownFields[cacheKey])]
                    throw new Error('Should never reach here')
                  }
                  return keys
                })
              ).then(results => [...new Set(results.flat())])
            )
          validKeys = await knownKeys[cacheKey]
        } else validKeys = validKeys.filter(key => key.length >= part.length && key.startsWith(part))
      }

      if (endsWithValidKey) {
        if (validKeys.length) classPathPrompts = ['.']
        else classPathPrompts = []
      } else classPathPrompts = validKeys.map(key => key.slice(parts[parts.length - 1].length))

      if (raw.length === 0 && suggestion) promptElement.textContent = suggestion
      else if (invalid) promptElement.textContent = ''
      else promptElement.textContent = classPathPrompts[classPathPromptOffset % classPathPrompts.length]

      inputElement.classList.toggle('invalid', invalid)

      const isValidClass = knownClassKeys.has(raw)
      const isValidMethod = knownMethodKeys.has(raw)
      const isValidField = knownFieldKeys.has(raw)
      const isValid = isValidClass || isValidMethod || isValidField

      inputElement.classList.toggle('bold', isValid)

      status =
        (isValidClass ? 1 : 0) + (isValidMethod ? 1 : 0) + (isValidField ? 1 : 0) > 1
          ? 'unknown'
          : isValidClass
            ? 'class'
            : isValidMethod
              ? 'method'
              : isValidField
                ? 'field'
                : invalid
                  ? 'invalid'
                  : 'path'

      statusElement.textContent = `[${status.toUpperCase()}]`

      for (const callback of callbacks) callback(raw, status)
    }
    update()

    return {
      get path() {
        return inputElement.value
      },
      get type() {
        return status
      },
      addCallback: callback => {
        callbacks.push(callback)
      }
    }
  }
})()

/**
 * @param {Versioned<AbstractMetadata | undefined>} entries
 * @returns {HTMLElement[]}
 */
const createUniqueElements = entries => {
  /** @type {HTMLElement[]} */
  const results = []
  /** @type {AbstractMetadata[]} */
  const uniqueResults = []
  /** @type {Version[]} */
  const emptyVersions = []
  for (const result of Object.values(entries))
    if (result && !uniqueResults.some(subResult => subResult.equals(result))) uniqueResults.push(result)
  for (const [version, result] of Object.entries(entries))
    if (!result || !uniqueResults.some(entry => entry.equals(result)))
      emptyVersions.push(/** @type {Version} */ (version))
  for (const result of uniqueResults) {
    /** @type {Version[]} */
    const versions = []
    for (const [version, subResult] of Object.entries(entries))
      if (subResult && result.equals(subResult)) versions.push(/** @type {Version} */ (version))
    const titleElement = document.createElement('div')
    if (uniqueResults.length === 1 && emptyVersions.length === 0) titleElement.textContent = 'All versions'
    else for (const version of versions) titleElement.textContent += ` ${version}`
    results.push(result.createElement(titleElement))
  }
  if (emptyVersions.length) {
    const wrapper = document.createElement('div')
    wrapper.classList.add('metadata-wrapper')
    wrapper.classList.add('empty')
    const titleElement = document.createElement('div')
    titleElement.classList.add('metadata-title')
    wrapper.append(titleElement)
    if (uniqueResults.length === 0) titleElement.textContent = 'All versions'
    else for (const version of emptyVersions) titleElement.textContent += ` ${version}`
    results.push(wrapper)
  }
  return results
}

const targetType = (() => {
  const anyElement = /** @type {HTMLInputElement} */ (document.getElementById('target_type_any'))
  const classElement = /** @type {HTMLInputElement} */ (document.getElementById('target_type_class'))
  const methodElement = /** @type {HTMLInputElement} */ (document.getElementById('target_type_method'))
  const fieldElement = /** @type {HTMLInputElement} */ (document.getElementById('target_type_field'))
  /** @type {'any' | 'class' | 'method' | 'field'} */
  let type = 'any'
  /** @type {((type: 'any' | 'class' | 'method' | 'field') => void)[]} */
  const callbacks = []
  for (const [element, result] of /** @type {[HTMLInputElement, 'any' | 'class' | 'method' | 'field'][]} */ ([
    [anyElement, 'any'],
    [classElement, 'class'],
    [methodElement, 'method'],
    [fieldElement, 'field']
  ]))
    element.addEventListener('click', () => {
      type = result
      for (const callback of callbacks) callback(result)
    })

  return {
    get value() {
      return type
    },
    /**
     * @param {(type: 'any' | 'class' | 'method' | 'field') => void} callback
     * @returns {void}
     */
    addCallback: callback => {
      callbacks.push(callback)
    }
  }
})()

const targetAccess = (() => {
  const staticAnyElement = /** @type {HTMLInputElement} */ (document.getElementById('target_access_static_either'))
  const staticTrueElement = /** @type {HTMLInputElement} */ (document.getElementById('target_access_static_true'))
  const staticFalseElement = /** @type {HTMLInputElement} */ (document.getElementById('target_access_static_false'))
  const publicAnyElement = /** @type {HTMLInputElement} */ (document.getElementById('target_access_public_either'))
  const publicTrueElement = /** @type {HTMLInputElement} */ (document.getElementById('target_access_public_true'))
  const publicFalseElement = /** @type {HTMLInputElement} */ (document.getElementById('target_access_public_false'))
  /** @type {'any' | 'true' | 'false'} */
  let isStatic = 'any'
  /** @type {'any' | 'true' | 'false'} */
  let isPublic = 'any'
  /** @type {((isStatic: 'any' | 'true' | 'false', isPublic: 'any' | 'true' | 'false') => void)[]} */
  const callbacks = []
  for (const [element, result] of /** @type {[HTMLInputElement, 'any' | 'true' | 'false'][]} */ ([
    [staticAnyElement, 'any'],
    [staticTrueElement, 'true'],
    [staticFalseElement, 'false']
  ]))
    element.addEventListener('click', () => {
      isStatic = result
      for (const callback of callbacks) callback(result, isPublic)
    })
  for (const [element, result] of /** @type {[HTMLInputElement, 'any' | 'true' | 'false'][]} */ ([
    [publicAnyElement, 'any'],
    [publicTrueElement, 'true'],
    [publicFalseElement, 'false']
  ]))
    element.addEventListener('click', () => {
      isPublic = result
      for (const callback of callbacks) callback(isStatic, result)
    })

  return {
    get isStatic() {
      return isStatic
    },
    get isPublic() {
      return isPublic
    },
    /**
     * @param {(isStatic: 'any' | 'true' | 'false', isPublic: 'any' | 'true' | 'false') => void} callback
     * @returns {void}
     */
    addCallback: callback => {
      callbacks.push(callback)
    }
  }
})()

const targetPath = createJavaSelector('check_target', 'any', 'net.minecraft.client.util.math.MatrixStack')

const resultsDiv = /** @type {HTMLDivElement} */ (document.getElementById('results'))
const updateResults = async () => {
  resultsDiv.innerHTML = ''

  const type = targetPath.type
  const path = targetPath.path

  /** @type {Versioned<AbstractMetadata | undefined>} */
  let unfilteredResults = await emptyVersioned()

  if (type === 'class') unfilteredResults = await getClassMetadata(path)
  if (type === 'method') unfilteredResults = await getMethodMetadata(path)
  if (type === 'field') unfilteredResults = await getFieldMetadata(path)

  unfilteredResults.map((_key, value) => {
    if (!value) return value
    if (targetType.value === 'class' && !(value instanceof ClassMetadata)) return undefined
    if (targetType.value === 'method' && !(value instanceof MethodMetadata)) return undefined
    if (targetType.value === 'field' && !(value instanceof FieldMetadata)) return undefined

    if (targetAccess.isPublic === 'true' && !value.isPublic) return undefined
    if (targetAccess.isPublic === 'false' && value.isPublic) return undefined
    if (!(value instanceof ClassMetadata) && targetAccess.isStatic === 'true' && !value.isStatic) return undefined
    if (!(value instanceof ClassMetadata) && targetAccess.isStatic === 'false' && value.isStatic) return undefined

    return value
  })

  /** @type {HTMLElement[]} */
  const results = createUniqueElements(unfilteredResults)

  for (const result of results) resultsDiv.append(result)
}

targetType.addCallback(() => updateResults())
targetPath.addCallback(() => updateResults())
targetAccess.addCallback(() => updateResults())

updateResults()

setTimeout(() => {
  const input = /** @type {HTMLInputElement} */ (document.querySelector('#check_target input'))
  input.value = 'com.mojang.serialization.Codec'
  input.dispatchEvent(new Event('input'))
}, 1_000)
