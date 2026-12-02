// What each page shows before it has data: while loading, when there's nothing, and when S1 or S2 fails.
import { screen, waitFor, within } from '@testing-library/react'
import { delay, http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { S2_URL } from '../config'
import { getDb, MACHINE_IDS } from '../mocks/db'
import { cors } from '../mocks/handlers'
import { server } from '../mocks/server'
import { renderApp, signInAs } from '../test/utils'

/** Answers `path` on S2 with a 503 the first `times` times, then lets the mock API answer */
function failS2(path: string, times = 1) {
  let calls = 0
  server.use(
    http.get(
      `${S2_URL}${path}`,
      cors(() => (++calls <= times ? HttpResponse.json({ message: 'S2 is restarting' }, { status: 503 }) : undefined)),
    ),
  )
}

/** Holds S2's answer to `path` back a little, so the loading state can be seen */
function slowS2(path: string) {
  server.use(
    http.get(
      `${S2_URL}${path}`,
      cors(async () => {
        await delay(150)
        return undefined
      }),
    ),
  )
}

describe('reports list states', () => {
  it('says it is loading, then shows the reports', async () => {
    slowS2('/reports')
    signInAs('tech1')
    renderApp('/reports')

    expect(await screen.findByRole('status')).toHaveTextContent('Loading the reports…')
    expect(await screen.findByText('4 reports')).toBeInTheDocument()
    expect(screen.queryByText('Loading the reports…')).not.toBeInTheDocument()
  })

  it('shows the error with Try again, which loads the list', async () => {
    failS2('/reports')
    signInAs('tech1')
    const { user } = renderApp('/reports')

    expect(await screen.findByRole('alert')).toHaveTextContent('S2 is restarting')
    expect(screen.queryByRole('table')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('4 reports')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('still lists the reports when the machines don’t load', async () => {
    failS2('/machines', 10)
    signInAs('tech1')
    renderApp('/reports')

    const table = await screen.findByRole('table')
    await waitFor(() => expect(within(table).getAllByText('Unknown machine')).toHaveLength(4))
  })

  it('invites a new user to report their first fault', async () => {
    getDb().reports = []
    signInAs('tech1')
    renderApp('/reports')

    expect(await screen.findByText('No reports yet')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Report a fault' })).toHaveAttribute('href', '/reports/new')
  })
})

describe('machines states', () => {
  it('shows the error with Try again, which loads the machines', async () => {
    failS2('/machines')
    signInAs('tech1')
    const { user } = renderApp('/machines')

    expect(await screen.findByRole('alert')).toHaveTextContent('S2 is restarting')
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('link', { name: 'CNC Lathe 01' })).toBeInTheDocument()
  })

  it('tells a manager to add the first machine, and a technician to ask for one', async () => {
    getDb().machines = []
    signInAs('manager1')
    renderApp('/machines')

    expect(await screen.findByText('No machines yet')).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: /Add the first machine|Add machine/ })[0]).toHaveAttribute(
      'href',
      '/machines/new',
    )

    signInAs('tech1')
    expect(await screen.findByText(/A manager adds the machines/)).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Add the first machine' })).not.toBeInTheDocument()
  })

  it('retries a machine’s history that didn’t load', async () => {
    failS2(`/machines/${MACHINE_IDS.cncLathe}/history`)
    signInAs('tech1')
    const { user } = renderApp(`/machines/${MACHINE_IDS.cncLathe}`)

    expect(await screen.findByRole('alert')).toHaveTextContent('S2 is restarting')
    await user.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('table')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('explains an empty history', async () => {
    getDb().history = getDb().history.filter((event) => event.machineId !== MACHINE_IDS.weldingRobot)
    signInAs('tech1')
    renderApp(`/machines/${MACHINE_IDS.weldingRobot}`)

    expect(await screen.findByText('No maintenance logged yet')).toBeInTheDocument()
    expect(screen.getByText('None yet')).toBeInTheDocument()
  })
})

describe('new report states', () => {
  it('shows no form when there is no machine to report on', async () => {
    getDb().machines = []
    signInAs('tech1')
    renderApp('/reports/new')

    expect(await screen.findByText('No machines to report on')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Send report' })).not.toBeInTheDocument()
  })
})

describe('report page states', () => {
  it('says it is loading, then shows the report', async () => {
    slowS2('/reports/:id')
    signInAs('tech1')
    renderApp('/reports/00000000-0000-4000-8000-000000000302')

    expect(await screen.findByText('Loading the report…')).toBeInTheDocument()
    expect(await screen.findByText('Oil leak under the main cylinder again')).toBeInTheDocument()
  })
})
