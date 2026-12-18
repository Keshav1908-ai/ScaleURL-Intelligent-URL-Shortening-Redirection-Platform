import { describe, expect, it } from 'vitest'
import { displayUrl, formatChange, formatCount, normalizeUrlInput } from './format'
import { PASSWORD_RULES } from './validation'

describe('normalizeUrlInput', () => {
  it('adds https:// to scheme-less input', () => {
    expect(normalizeUrlInput('example.com/page')).toBe('https://example.com/page')
    expect(normalizeUrlInput('  //cdn.example.com/x ')).toBe('https://cdn.example.com/x')
  })
  it('keeps explicit schemes, including ones the server will reject', () => {
    expect(normalizeUrlInput('http://example.com')).toBe('http://example.com')
    expect(normalizeUrlInput('javascript:alert(1)')).toBe('javascript:alert(1)')
    expect(normalizeUrlInput('ftp://files.example.com')).toBe('ftp://files.example.com')
  })
})

describe('number formatting', () => {
  it('uses full numbers below ten thousand', () => {
    expect(formatCount(1284)).toBe((1284).toLocaleString())
    expect(formatCount(null)).toBe('–')
  })
  it('signs and rounds percentage changes', () => {
    expect(formatChange(12.345)).toBe('+12%')
    expect(formatChange(-3.26)).toBe('-3.3%')
    expect(formatChange(null)).toBeNull()
  })
  it('strips the scheme for display', () => {
    expect(displayUrl('https://sclurl.io/abc/')).toBe('sclurl.io/abc')
  })
})

describe('password rules mirror the backend pattern', () => {
  const backend = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{8,72}$/
  it.each(['Password1', 'short1A', 'alllowercase1', 'ALLUPPER1', 'NoDigitsHere', 'A1' + 'a'.repeat(70), 'A1' + 'a'.repeat(71)])('agrees on %s', (pw) => {
    expect(PASSWORD_RULES.every((r) => r.test(pw))).toBe(backend.test(pw))
  })
})
