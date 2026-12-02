import type { MaintenanceType } from '../api/types'
import type { ServiceSchedule } from '../schedule'

const TYPE_LABELS: Record<MaintenanceType, string> = {
  PREVENTIVE: 'Preventive',
  CORRECTIVE: 'Corrective',
  INSPECTION: 'Inspection',
}

/** The kind of work in a maintenance log entry */
export function MaintenanceTypeBadge({ type }: { type: MaintenanceType }) {
  return (
    <span className="badge" data-maintenance={type}>
      {TYPE_LABELS[type]}
    </span>
  )
}

/** How soon the next preventive service is: red when overdue, gold within 14 days, teal after that. */
export function DueBadge({ schedule }: { schedule: ServiceSchedule }) {
  const { daysLeft, state } = schedule
  const label =
    state === 'overdue'
      ? `Overdue by ${days(-daysLeft)}`
      : daysLeft === 0
        ? 'Due today'
        : state === 'soon'
          ? `Due in ${days(daysLeft)}`
          : `In ${days(daysLeft)}`
  return (
    <span className="badge" data-due={state}>
      {label}
    </span>
  )
}

function days(count: number): string {
  return count === 1 ? '1 day' : `${count} days`
}
