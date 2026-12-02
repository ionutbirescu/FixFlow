import { describe, expect, it } from 'vitest'
import { localDay, serviceSchedule } from './schedule'

const machine = { installedAt: '2026-01-10', serviceIntervalDays: 30 }
// Noon, so the local day is the same in every time zone from UTC-11 to UTC+11
const today = new Date('2026-12-02T12:00:00Z')
const event = (performedAt: string, type: 'PREVENTIVE' | 'CORRECTIVE' | 'INSPECTION' = 'PREVENTIVE') => ({
  performedAt,
  type,
})

describe('serviceSchedule', () => {
  it('counts from the last preventive service, whatever the order of the history', () => {
    const schedule = serviceSchedule(
      machine,
      [event('2026-10-01T09:00:00Z'), event('2026-11-20T09:00:00Z'), event('2026-11-01T09:00:00Z')],
      today,
    )
    expect(schedule).toEqual({ lastService: '2026-11-20', due: '2026-12-20', daysLeft: 18, state: 'ok' })
  })

  it('ignores corrective work and inspections', () => {
    const schedule = serviceSchedule(
      machine,
      [event('2026-11-10T09:00:00Z'), event('2026-11-30T09:00:00Z', 'CORRECTIVE'), event('2026-12-01T09:00:00Z', 'INSPECTION')],
      today,
    )
    expect(schedule).toMatchObject({ lastService: '2026-11-10', due: '2026-12-10', daysLeft: 8, state: 'soon' })
  })

  it('counts from the installation day when there was no preventive service yet', () => {
    expect(serviceSchedule({ installedAt: '2026-11-25', serviceIntervalDays: 7 }, [], today)).toEqual({
      lastService: null,
      due: '2026-12-02',
      daysLeft: 0,
      state: 'soon',
    })
  })

  it('says how many days a service is overdue', () => {
    expect(serviceSchedule(machine, [event('2026-09-23T09:00:00Z')], today)).toMatchObject({
      due: '2026-10-23',
      daysLeft: -40,
      state: 'overdue',
    })
  })

  it('flags a service due within 14 days, not later', () => {
    const dueIn = (days: number) =>
      serviceSchedule({ installedAt: '2026-12-02', serviceIntervalDays: days }, [], today).state
    expect(dueIn(14)).toBe('soon')
    expect(dueIn(15)).toBe('ok')
  })
})

describe('localDay', () => {
  it('gives the date in the local time zone', () => {
    expect(localDay(new Date(2026, 0, 5, 23, 30))).toBe('2026-01-05')
  })
})
