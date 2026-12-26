/** @import { UniqueString } from "./baseTypes.d.js" */

/**
 * @typedef {UniqueString<string,'version'>} Version
 * @typedef {{ Version: Version }} KnownUniqueStringTypes
 */

/**
 * @template T
 * @typedef {{ [key: Version]: T }} Versioned<T>
 */

/**
 * @param {(key: string, value: any) => any} callback
 * @returns {object}
 */ // @ts-expect-error
Object.prototype.map = function (callback) {
  // @ts-expect-error
  for (const key of Object.keys(this)) this[key] = callback(key, this[key])
  return this
}

/**
 * @param {(key: string, value: any) => any} callback
 * @returns {object}
 */ // @ts-expect-error
Object.prototype.toMapped = function (callback) {
  const obj = {}
  // @ts-expect-error
  for (const key of Object.keys(this)) obj[key] = callback(key, this[key])
  return obj
}

export default {}

// const obj = { a: 'A', b: 'B', c: 'C' }
// const obj2 = obj.toMapped((key, value) => key + value)
// console.log(obj)
// console.log(obj2)
