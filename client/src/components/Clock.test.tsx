import { act, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Clock } from './Clock'

afterEach(() => {
  vi.useRealTimers()
})

describe('Clock', () => {
  it('shows the day and time, and keeps up with the minutes', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(2026, 11, 2, 14, 5, 50)) // local time, a Wednesday

    render(<Clock />)
    expect(screen.getByText('Wednesday 14:05')).toBeInTheDocument()

    act(() => vi.advanceTimersByTime(15_000))
    expect(screen.getByText('Wednesday 14:06')).toBeInTheDocument()
  })
})
