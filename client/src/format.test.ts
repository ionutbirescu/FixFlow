import { describe, expect, it } from 'vitest'
import { MAX_IMAGE_BYTES } from './api/types'
import { formatBytes, formatDate, sentence } from './format'

describe('formatBytes', () => {
  it.each([
    [512, '512 B'],
    [2048, '2 KB'],
    [1500, '2 KB'],
    [3 * 1024 * 1024, '3 MB'],
    [2.41 * 1024 * 1024, '2.5 MB'],
    [MAX_IMAGE_BYTES, '10 MB'],
    // Rounds up, so a file just over the limit never reads as within it
    [MAX_IMAGE_BYTES + 1, '10.1 MB'],
  ])('shows %i bytes as %s', (bytes, text) => {
    expect(formatBytes(bytes)).toBe(text)
  })
})

describe('formatDate', () => {
  it('shows a plain date as that day, whatever the time zone', () => {
    expect(formatDate('2026-11-29')).toBe('Sun, 29 Nov 2026')
    expect(formatDate('2027-01-01')).toBe('Fri, 1 Jan 2027')
  })
})

describe('sentence', () => {
  it('ends a server message with a full stop, once', () => {
    expect(sentence('S2 is restarting')).toBe('S2 is restarting.')
    expect(sentence('Try again.')).toBe('Try again.')
    expect(sentence('Really?')).toBe('Really?')
  })
})
