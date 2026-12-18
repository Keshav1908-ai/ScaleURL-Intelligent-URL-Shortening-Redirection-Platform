import { describe, expect, it } from 'vitest'
import { axisNumber, niceMax } from './time'

describe('niceMax', () => {
  it.each([
    [0, 4],
    [3, 4],
    [7, 8],
    [108, 120],
    [450, 500],
    [9, 12],
    [1001, 1200],
    [20_000, 20_000],
  ])('rounds %i up to %i', (input, expected) => {
    expect(niceMax(input)).toBe(expected)
  })

  it('always yields integer quarter ticks', () => {
    for (let n = 1; n < 5000; n += 7) {
      const m = niceMax(n)
      expect(m).toBeGreaterThanOrEqual(n)
      expect(Number.isInteger(m / 4)).toBe(true)
    }
  })
})

describe('axisNumber', () => {
  it('keeps full numbers under ten thousand and compacts above', () => {
    expect(axisNumber(9999)).toBe((9999).toLocaleString())
    expect(axisNumber(12_000)).toMatch(/12/)
  })
})
