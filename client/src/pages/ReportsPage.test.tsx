import { act, screen, waitFor, within } from '@testing-library/react'
import type { UserEvent } from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { createReport, POLL_INTERVAL_MS } from '../api/reports'
import { getDb, MACHINE_IDS, mockSettings, USER_IDS } from '../mocks/db'
import { localDay } from '../schedule'
import { renderApp, signInAs } from '../test/utils'
import { PAGE_SIZE } from './ReportsPage'

afterEach(() => {
  vi.useRealTimers()
})

/** The rows of the table, as [description, machine, status, severity] */
async function rows() {
  const table = await screen.findByRole('table')
  return within(table)
    .getAllByRole('row')
    .slice(1) // the header
    .map((row) => {
      const cells = within(row).getAllByRole('cell')
      return [cells[0], cells[1], cells[3], cells[4]].map((cell) => cell.textContent)
    })
}

/**
 * Picks `name` in the Machine filter. The machines come from their own request, which can answer after the
 * reports do, so wait for the option first.
 */
async function filterByMachine(user: UserEvent, name: string) {
  await screen.findByRole('option', { name })
  await user.selectOptions(screen.getByRole('combobox', { name: 'Machine' }), name)
}

/** Adds `count` of tech1's reports, a minute apart, older than the seeded ones */
function addReports(count: number) {
  const { reports } = getDb()
  for (let i = 0; i < count; i++) {
    reports.push({
      id: crypto.randomUUID(),
      machineId: MACHINE_IDS.cncLathe,
      userId: USER_IDS.tech1,
      imageId: crypto.randomUUID(),
      description: `Old report ${i + 1}`,
      status: 'FAILED',
      createdAt: new Date(Date.now() - (30 * 24 * 60 + i) * 60_000).toISOString(),
      completedAt: new Date().toISOString(),
      error: 'Test',
      aiReport: null,
    })
  }
}

describe('reports list', () => {
  it('shows a technician their own reports, newest first', async () => {
    signInAs('tech1')
    renderApp('/reports')

    expect(await screen.findByRole('heading', { name: 'Reports' })).toBeInTheDocument()
    expect(screen.getByText('Your reports, newest first.')).toBeInTheDocument()
    await waitFor(async () =>
      expect(await rows()).toEqual([
        ['Torch cable insulation looks worn near the wrist', 'Welding Robot 05', 'Done', 'Low'],
        ['Oil leak under the main cylinder again', 'Hydraulic Press 02', 'Done', 'High'],
        ['Loud noise and vibration from the drive roller', 'Conveyor Belt 03', 'Done', 'Medium'],
        ['Coolant pump does not start', 'CNC Lathe 01', 'Failed', '—None'],
      ]),
    )
    expect(screen.getByText('4 reports')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Pages' })).not.toBeInTheDocument()
  })

  it('shows a manager everyone’s reports', async () => {
    signInAs('manager1')
    renderApp('/reports')

    expect(await screen.findByText("Everyone's reports, newest first.")).toBeInTheDocument()
    expect(await screen.findByText('5 reports')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Burning smell and smoke from the motor housing' })).toBeInTheDocument()
  })

  it('opens a report from its row', async () => {
    signInAs('tech1')
    const { router, user } = renderApp('/reports')

    await user.click(await screen.findByRole('link', { name: 'Oil leak under the main cylinder again' }))

    expect(router.state.location.pathname).toBe('/reports/00000000-0000-4000-8000-000000000302')
    // Not the "Report" heading: the page swaps it for a new one when the report arrives, so a heading found
    // while it loads can be gone by the time it's checked. The description is only there once it has loaded.
    expect(await screen.findByText('Oil leak under the main cylinder again')).toHaveClass('report-description')
  })

  it('filters by status and by machine, in the URL, and clears the filters', async () => {
    signInAs('tech1')
    const { router, user } = renderApp('/reports')
    await screen.findByText('4 reports')

    await user.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'Failed')
    expect(router.state.location.search).toBe('?status=FAILED')
    await waitFor(async () => expect(await rows()).toEqual([['Coolant pump does not start', 'CNC Lathe 01', 'Failed', '—None']]))

    await user.selectOptions(screen.getByRole('combobox', { name: 'Status' }), 'Any status')
    await filterByMachine(user, 'Hydraulic Press 02')
    expect(router.state.location.search).toBe(`?machine=${MACHINE_IDS.hydraulicPress}`)
    await waitFor(async () => expect((await rows()).map(([description]) => description)).toEqual(['Oil leak under the main cylinder again']))

    await user.click(screen.getByRole('button', { name: 'Clear filters' }))
    expect(router.state.location.search).toBe('')
    expect(await screen.findByText('4 reports')).toBeInTheDocument()
  })

  it('filters by a range of days, both included', async () => {
    signInAs('tech1')
    const day = (daysAgo: number) => localDay(new Date(Date.now() - daysAgo * 24 * 60 * 60 * 1000))
    // The seeded leak report is from 2 days ago; the torch report from today, the noise report from 6 days ago
    renderApp(`/reports?from=${day(3)}&to=${day(1)}`)

    await waitFor(async () => expect((await rows()).map(([description]) => description)).toEqual(['Oil leak under the main cylinder again']))
    expect(screen.getByLabelText('From')).toHaveValue(day(3))
    expect(screen.getByLabelText('To')).toHaveValue(day(1))
  })

  it('says when no report matches the filters', async () => {
    signInAs('tech1')
    renderApp('/reports?status=PENDING')

    expect(await screen.findByText('No matching reports')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Clear filters' })).toBeInTheDocument()
  })

  it('says when there are no reports at all', async () => {
    getDb().reports = []
    signInAs('tech1')
    renderApp('/reports')

    expect(await screen.findByText(/No reports yet/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Report a fault' })).toHaveAttribute('href', '/reports/new')
  })

  it('pages through the reports with links', async () => {
    addReports(12) // 16 in all: two pages
    signInAs('tech1')
    const { router, user } = renderApp('/reports')

    expect(await screen.findByText('1–10 of 16 reports')).toBeInTheDocument()
    expect(await rows()).toHaveLength(PAGE_SIZE)
    const pages = screen.getByRole('navigation', { name: 'Pages' })
    expect(within(pages).getByText('Page 1 of 2')).toBeInTheDocument()

    await user.click(within(pages).getByRole('link', { name: 'Next' }))

    expect(router.state.location.search).toBe('?page=2')
    expect(await screen.findByText('11–16 of 16 reports')).toBeInTheDocument()
    expect(await rows()).toHaveLength(6)
    expect(within(screen.getByRole('navigation', { name: 'Pages' })).queryByRole('link', { name: 'Next' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Previous' }))
    expect(router.state.location.search).toBe('')
    expect(await screen.findByText('1–10 of 16 reports')).toBeInTheDocument()
  })

  it('goes back to the first page when a filter changes', async () => {
    addReports(12)
    signInAs('tech1')
    const { router, user } = renderApp('/reports?page=2')
    await screen.findByText('11–16 of 16 reports')

    await filterByMachine(user, 'CNC Lathe 01')

    expect(router.state.location.search).toBe(`?machine=${MACHINE_IDS.cncLathe}`)
    expect(await screen.findByText('1–10 of 13 reports')).toBeInTheDocument()
  })

  it('offers a way back from a page past the end', async () => {
    signInAs('tech1')
    renderApp('/reports?page=5')

    expect(await screen.findByText("There's no page 5")).toBeInTheDocument()
    expect(screen.getByText('All the reports fit on one page.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Go to page 1' })).toHaveAttribute('href', '/reports')
  })

  it('reads the page again while a report on it is pending, then stops', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'], shouldAdvanceTime: true })
    mockSettings.processingMs = 4_000
    signInAs('tech1')
    await createReport({
      image: new File([new Uint8Array([1])], 'photo.png', { type: 'image/png' }),
      machineId: MACHINE_IDS.hydraulicPress,
      description: 'Smoke from the pump',
    })
    renderApp('/reports')

    const newest = async () => (await rows())[0]
    await waitFor(async () => expect(await newest()).toEqual(['Smoke from the pump', 'Hydraulic Press 02', 'Pending', '—None']))

    await act(() => vi.advanceTimersByTimeAsync(POLL_INTERVAL_MS))
    await act(() => vi.advanceTimersByTimeAsync(POLL_INTERVAL_MS))

    await waitFor(async () => expect(await newest()).toEqual(['Smoke from the pump', 'Hydraulic Press 02', 'Done', 'Critical']))
  })
})
