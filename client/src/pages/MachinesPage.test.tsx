import { screen, waitFor, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMachine } from '../api/machines'
import { S1_URL } from '../config'
import { getDb, MACHINE_IDS, resetDb } from '../mocks/db'
import { cors } from '../mocks/handlers'
import { server } from '../mocks/server'
import { renderApp, signInAs } from '../test/utils'

// The seeded history is dated relative to today. A fixed noon (UTC) gives the same local day in any time zone.
beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-12-02T12:00:00Z'))
  resetDb()
})

afterEach(() => {
  vi.useRealTimers()
})

/** The rows of the machine table, as [name, next service] */
async function machineRows() {
  const table = await screen.findByRole('table')
  return within(table)
    .getAllByRole('row')
    .slice(1)
    .map((row) => {
      const cells = within(row).getAllByRole('cell')
      return [cells[0].textContent, within(cells[4]).queryByText(/days|today/)?.textContent ?? cells[4].textContent]
    })
}

describe('machines list', () => {
  it('shows every machine by name, with when its next service is due', async () => {
    signInAs('tech1')
    renderApp('/machines')

    expect(await screen.findByRole('heading', { name: 'Machines' })).toBeInTheDocument()
    // Counted from each machine's last preventive service, as V2__seed.sql describes
    await waitFor(async () =>
      expect(await machineRows()).toEqual([
        ['Air Compressor 04', 'Due in 8 days'],
        ['CNC Lathe 01', 'In 25 days'],
        ['Conveyor Belt 03', 'Due in 3 days'],
        ['Hydraulic Press 02', 'Overdue by 70 days'],
        ['Welding Robot 05', 'In 35 days'],
      ]),
    )
    expect(screen.getByText('Overdue by 70 days')).toHaveAttribute('data-due', 'overdue')
    expect(screen.queryByRole('link', { name: 'Add machine' })).not.toBeInTheDocument()
  })

  it('lets managers add a machine from the list', async () => {
    signInAs('manager1')
    renderApp('/machines')
    expect(await screen.findByRole('link', { name: 'Add machine' })).toHaveAttribute('href', '/machines/new')
  })
})

describe('machine page', () => {
  it('shows the machine, its next service and its history, newest first', async () => {
    signInAs('tech1')
    renderApp(`/machines/${MACHINE_IDS.hydraulicPress}`)

    expect(await screen.findByRole('heading', { name: 'Hydraulic Press 02' })).toBeInTheDocument()
    expect(screen.getByText('HPX-250 · Hall A')).toBeInTheDocument()
    expect(screen.getByText('60 days')).toBeInTheDocument()
    expect(await screen.findByText('Overdue by 70 days')).toBeInTheDocument()

    const history = within(screen.getByRole('table'))
      .getAllByRole('row')
      .slice(1)
      .map((row) => within(row).getAllByRole('cell').slice(1).map((cell) => cell.textContent))
    expect(history).toEqual([
      ['Inspection', 'Slight oil seepage at the main cylinder seal again; keep an eye on it', 'tech1'],
      ['Preventive', 'Hydraulic oil and return filter changed', 'tech1'],
      ['Corrective', 'Replaced the main cylinder seal after an oil leak', 'HydroServ Ltd'],
      ['Preventive', 'Accumulator pre-charge checked, oil topped up', 'tech1'],
      ['Preventive', 'Hydraulic oil and return filter changed', 'tech1'],
    ])

    expect(screen.getByRole('link', { name: 'Reports for this machine' })).toHaveAttribute(
      'href',
      `/reports?machine=${MACHINE_IDS.hydraulicPress}`,
    )
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument()
  })

  it('opens a new report with the machine already picked', async () => {
    signInAs('tech1')
    const { user } = renderApp(`/machines/${MACHINE_IDS.conveyorBelt}`)

    await user.click(await screen.findByRole('link', { name: 'Report a fault' }))

    expect(await screen.findByRole('heading', { name: 'New report' })).toBeInTheDocument()
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Machine' })).toHaveDisplayValue('Conveyor Belt 03 · Hall B'),
    )
  })

  it('says when there is no such machine', async () => {
    signInAs('tech1')
    renderApp('/machines/00000000-0000-4000-8000-000000000999')
    expect(await screen.findByRole('heading', { name: 'Machine not found' })).toBeInTheDocument()
  })
})

describe('managing machines', () => {
  it('adds a machine and opens its page', async () => {
    signInAs('manager1')
    const { router, user } = renderApp('/machines/new')

    await user.type(await screen.findByRole('textbox', { name: 'Name' }), 'Lathe 06')
    await user.type(screen.getByRole('textbox', { name: 'Model' }), 'Haas ST-20')
    await user.type(screen.getByRole('textbox', { name: 'Location' }), 'Hall C')
    await user.type(screen.getByLabelText('Installed on'), '2026-11-20')
    await user.type(screen.getByRole('spinbutton', { name: 'Service every (days)' }), '30')
    await user.click(screen.getByRole('button', { name: 'Add machine' }))

    expect(await screen.findByRole('heading', { name: 'Lathe 06' })).toBeInTheDocument()
    const added = getDb().machines.find((machine) => machine.name === 'Lathe 06')!
    expect(added).toMatchObject({ model: 'Haas ST-20', location: 'Hall C', installedAt: '2026-11-20', serviceIntervalDays: 30 })
    expect(router.state.location.pathname).toBe(`/machines/${added.id}`)
    expect(screen.getByText('Added Lathe 06.')).toBeInTheDocument()
    // Counted from the installation until a preventive service is logged
    expect(await screen.findByText('None yet')).toBeInTheDocument()
    expect(await screen.findByText('In 18 days')).toBeInTheDocument()
    // The notice is shown once: it's no longer in the history entry
    await waitFor(() => expect(router.state.location.state).toBeNull())
  })

  it('asks for real text, not just spaces', async () => {
    signInAs('manager1')
    const { user } = renderApp('/machines/new')

    await user.type(await screen.findByRole('textbox', { name: 'Name' }), '   ')
    await user.type(screen.getByRole('textbox', { name: 'Model' }), 'X')
    await user.type(screen.getByRole('textbox', { name: 'Location' }), 'Y')
    await user.type(screen.getByLabelText('Installed on'), '2026-11-20')
    await user.type(screen.getByRole('spinbutton', { name: 'Service every (days)' }), '30')
    await user.click(screen.getByRole('button', { name: 'Add machine' }))

    expect(screen.getByRole('alert')).toHaveTextContent('Fill in the name, model and location.')
    expect(getDb().machines).toHaveLength(5)
  })

  it('saves changes to a machine', async () => {
    signInAs('manager1')
    const { router, user } = renderApp(`/machines/${MACHINE_IDS.cncLathe}/edit`)

    const location = await screen.findByRole('textbox', { name: 'Location' })
    expect(location).toHaveValue('Hall A')
    expect(screen.getByRole('spinbutton', { name: 'Service every (days)' })).toHaveValue(90)
    await user.clear(location)
    await user.type(location, 'Hall C')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Haas ST-10 · Hall C')).toBeInTheDocument()
    expect(screen.getByText('Saved your changes.')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(`/machines/${MACHINE_IDS.cncLathe}`)
  })

  it('shows S1’s message when it refuses the machine', async () => {
    server.use(
      http.put(
        `${S1_URL}/machines/:id`,
        cors(() => HttpResponse.json({ message: 'name must be at most 100 characters long' }, { status: 400 })),
      ),
    )
    signInAs('manager1')
    const { router, user } = renderApp(`/machines/${MACHINE_IDS.cncLathe}/edit`)

    await user.click(await screen.findByRole('button', { name: 'Save changes' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('name must be at most 100 characters long.')
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeEnabled()
    expect(router.state.location.pathname).toBe(`/machines/${MACHINE_IDS.cncLathe}/edit`)
  })

  it('deletes a machine after asking, and says so on the list', async () => {
    signInAs('manager1')
    const machine = await createMachine({
      name: 'Old Drill 07',
      model: 'D-1',
      location: 'Store',
      installedAt: '2010-01-01',
      serviceIntervalDays: 365,
    })
    const { router, user } = renderApp(`/machines/${machine.id}/edit`)

    // Changing your mind keeps it
    await user.click(await screen.findByRole('button', { name: 'Delete machine' }))
    expect(screen.getByText(/and its maintenance history\? This can't be undone/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Keep it' })).toHaveFocus()
    await user.click(screen.getByRole('button', { name: 'Keep it' }))
    expect(getDb().machines.some(({ id }) => id === machine.id)).toBe(true)

    await user.click(screen.getByRole('button', { name: 'Delete machine' }))
    await user.click(screen.getByRole('button', { name: 'Delete' }))

    expect(await screen.findByRole('heading', { name: 'Machines' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/machines')
    expect(screen.getByText('Deleted Old Drill 07.')).toBeInTheDocument()
    expect(getDb().machines.some(({ id }) => id === machine.id)).toBe(false)
    expect(await screen.findByRole('link', { name: 'Hydraulic Press 02' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Old Drill 07' })).not.toBeInTheDocument()
  })

  it('keeps a machine that still has reports, and says why', async () => {
    signInAs('manager1')
    const { router, user } = renderApp(`/machines/${MACHINE_IDS.hydraulicPress}/edit`)

    await user.click(await screen.findByRole('button', { name: 'Delete machine' }))
    await user.click(screen.getByRole('button', { name: 'Delete' }))

    expect(await screen.findByRole('alert')).toHaveTextContent("Hydraulic Press 02 still has reports, so it can't be deleted.")
    expect(router.state.location.pathname).toBe(`/machines/${MACHINE_IDS.hydraulicPress}/edit`)
    expect(getDb().machines.some(({ id }) => id === MACHINE_IDS.hydraulicPress)).toBe(true)
  })

  it('shows technicians the machine page without an Edit link', async () => {
    signInAs('tech1')
    renderApp(`/machines/${MACHINE_IDS.cncLathe}`)
    expect(await screen.findByRole('heading', { name: 'CNC Lathe 01' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Edit' })).not.toBeInTheDocument()

    signInAs('manager1')
    expect(await screen.findByRole('link', { name: 'Edit' })).toHaveAttribute('href', `/machines/${MACHINE_IDS.cncLathe}/edit`)
  })
})
