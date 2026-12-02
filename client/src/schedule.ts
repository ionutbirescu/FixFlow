// When a machine is next due for preventive service: its interval after the last PREVENTIVE event in its
// history, or after it was installed if it has none. The same rule V2__seed.sql's comments count with.
import type { MachineDto, MaintenanceEventDto } from './api/types'

/** A machine due within this many days is flagged as due soon */
export const DUE_SOON_DAYS = 14

export type DueState = 'overdue' | 'soon' | 'ok'

export interface ServiceSchedule {
  /** The day of the last preventive service (ISO date), or `null` if there was none yet */
  lastService: string | null
  /** The day the next one is due (ISO date) */
  due: string
  /** Days from today until `due`: 0 is today, negative is overdue */
  daysLeft: number
  state: DueState
}

const DAY_MS = 24 * 60 * 60 * 1000

/** `history` may be in any order. `today` is the user's local day. */
export function serviceSchedule(
  machine: Pick<MachineDto, 'installedAt' | 'serviceIntervalDays'>,
  history: readonly Pick<MaintenanceEventDto, 'performedAt' | 'type'>[],
  today: Date = new Date(),
): ServiceSchedule {
  const lastService =
    history
      .filter((event) => event.type === 'PREVENTIVE')
      .map((event) => localDay(new Date(event.performedAt)))
      .sort()
      .at(-1) ?? null
  const due = dayNumber(lastService ?? machine.installedAt) + machine.serviceIntervalDays
  const daysLeft = due - dayNumber(localDay(today))
  return {
    lastService,
    due: new Date(due * DAY_MS).toISOString().slice(0, 10),
    daysLeft,
    state: daysLeft < 0 ? 'overdue' : daysLeft <= DUE_SOON_DAYS ? 'soon' : 'ok',
  }
}

/** The ISO date of an instant in the user's time zone: 2026-12-02 */
export function localDay(instant: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${instant.getFullYear()}-${pad(instant.getMonth() + 1)}-${pad(instant.getDate())}`
}

/** Days since 1970-01-01 for an ISO date, counted in UTC so no daylight-saving change shifts it */
function dayNumber(date: string): number {
  const [year, month, day] = date.split('-').map(Number)
  return Date.UTC(year, month - 1, day) / DAY_MS
}
