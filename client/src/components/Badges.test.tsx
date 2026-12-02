import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import type { ServiceSchedule } from '../schedule'
import { DueBadge, MaintenanceTypeBadge } from './MachineBadges'
import { SeverityBadge, StatusBadge } from './ReportBadges'

describe('StatusBadge', () => {
  it.each([
    ['PENDING', 'Pending'],
    ['DONE', 'Done'],
    ['FAILED', 'Failed'],
  ] as const)('shows %s as "%s", coloured by status', (status, label) => {
    render(<StatusBadge status={status} />)
    expect(screen.getByText(label)).toHaveAttribute('data-status', status)
  })
})

describe('SeverityBadge', () => {
  it.each([
    ['LOW', 'Low', 1],
    ['MEDIUM', 'Medium', 2],
    ['HIGH', 'High', 3],
    ['CRITICAL', 'Critical', 4],
  ] as const)('shows %s as "%s" with %i of 4 bars lit', (severity, label, lit) => {
    const { container } = render(<SeverityBadge severity={severity} />)
    expect(screen.getByText(label)).toHaveAttribute('data-severity', severity)
    expect(container.querySelectorAll('.severity-level i')).toHaveLength(4)
    expect(container.querySelectorAll('.severity-level i.on')).toHaveLength(lit)
    // The bars are decoration; the word is what screen readers read
    expect(container.querySelector('.severity-level')).toHaveAttribute('aria-hidden', 'true')
  })
})

describe('DueBadge', () => {
  const schedule = (daysLeft: number, state: ServiceSchedule['state']): ServiceSchedule => ({
    lastService: null,
    due: '2026-12-02',
    daysLeft,
    state,
  })

  it.each([
    [-70, 'overdue', 'Overdue by 70 days'],
    [-1, 'overdue', 'Overdue by 1 day'],
    [0, 'soon', 'Due today'],
    [1, 'soon', 'Due in 1 day'],
    [14, 'soon', 'Due in 14 days'],
    [25, 'ok', 'In 25 days'],
  ] as const)('says %i days left (%s) as "%s"', (daysLeft, state, label) => {
    render(<DueBadge schedule={schedule(daysLeft, state)} />)
    expect(screen.getByText(label)).toHaveAttribute('data-due', state)
  })
})

describe('MaintenanceTypeBadge', () => {
  it.each([
    ['PREVENTIVE', 'Preventive'],
    ['CORRECTIVE', 'Corrective'],
    ['INSPECTION', 'Inspection'],
  ] as const)('shows %s as "%s"', (type, label) => {
    render(<MaintenanceTypeBadge type={type} />)
    expect(screen.getByText(label)).toHaveAttribute('data-maintenance', type)
  })
})
