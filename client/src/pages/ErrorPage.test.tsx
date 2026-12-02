import { render, screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { S2_URL } from '../config'
import { cors } from '../mocks/handlers'
import { server } from '../mocks/server'
import { renderApp, signInAs } from '../test/utils'
import { ErrorPage } from './ErrorPage'

function Crash(): never {
  throw new Error('Cannot read properties of null')
}

beforeEach(() => {
  // React and the router log the crash; the tests expect it
  vi.spyOn(console, 'error').mockImplementation(() => {})
  vi.spyOn(console, 'warn').mockImplementation(() => {})
})

afterEach(() => {
  vi.restoreAllMocks()
})

describe('ErrorPage', () => {
  it('stands alone, with the error and a Reload button', () => {
    const router = createMemoryRouter([{ path: '/', element: <Crash />, errorElement: <ErrorPage /> }])
    render(<RouterProvider router={router} />)

    expect(screen.getByRole('main')).toHaveClass('panel')
    expect(screen.getByRole('heading', { name: 'Something went wrong' })).toBeInTheDocument()
    expect(screen.getByText('Cannot read properties of null')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reload' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Back to reports' })).not.toBeInTheDocument()
  })

  it('keeps the menu when a page inside the frame crashes, and the user can move on', async () => {
    // A report that breaks the page: S2 sends recommendations: null
    server.use(
      http.get<{ id: string }>(
        `${S2_URL}/reports/:id`,
        cors(({ params }) =>
          HttpResponse.json({
            id: params.id,
            machineId: '00000000-0000-4000-8000-000000000101',
            userId: '00000000-0000-4000-8000-000000000001',
            imageId: '00000000-0000-4000-8000-000000000400',
            description: 'Broken data',
            status: 'DONE',
            createdAt: '2026-11-22T14:05:00Z',
            completedAt: '2026-11-22T14:05:12Z',
            error: null,
            aiReport: {
              id_image: '00000000-0000-4000-8000-000000000400',
              report: 'x',
              severity: 'LOW',
              recommendations: null,
              nextServiceDate: '2026-12-01',
            },
          }),
        ),
      ),
    )
    signInAs('tech1')
    const { user } = renderApp('/reports/00000000-0000-4000-8000-000000000300')

    expect(await screen.findByRole('heading', { name: 'Something went wrong' })).toBeInTheDocument()
    expect(screen.getByText(/This page crashed/)).toBeInTheDocument()
    // Still inside the frame: the menu and the user are there
    expect(screen.getByRole('navigation', { name: 'Main' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Back to reports' }))
    expect(await screen.findByRole('heading', { name: 'Reports' })).toBeInTheDocument()
  })
})
