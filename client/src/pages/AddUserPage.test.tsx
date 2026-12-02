import { screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { login } from '../api/auth'
import { S1_URL } from '../config'
import { getDb } from '../mocks/db'
import { cors } from '../mocks/handlers'
import { server } from '../mocks/server'
import { renderApp, signInAs } from '../test/utils'

function openAddUser() {
  signInAs('manager1')
  const view = renderApp('/users/new')
  const fields = {
    username: () => screen.getByLabelText('Username'),
    password: () => screen.getByLabelText('Password'),
    submit: () => screen.getByRole('button', { name: 'Add user' }),
  }
  return { ...view, fields }
}

describe('Add user page', () => {
  it('adds a technician, who can then sign in, and empties the form for the next one', async () => {
    const { user, fields } = openAddUser()

    expect(await screen.findByRole('heading', { name: 'Add user' })).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Technician' })).toBeChecked()
    await user.type(fields.username(), '  tech2 ')
    await user.type(fields.password(), 'secret1')
    await user.click(fields.submit())

    expect(await screen.findByRole('status')).toHaveTextContent(
      'Added tech2 as a technician. They can sign in now with the password you set.',
    )
    expect(fields.username()).toHaveValue('')
    expect(fields.password()).toHaveValue('')
    expect(fields.username()).toHaveFocus()
    await expect(login({ username: 'tech2', password: 'secret1' })).resolves.toMatchObject({ role: 'TECHNICIAN' })
  })

  it('adds a manager', async () => {
    const { user, fields } = openAddUser()

    await user.type(await screen.findByLabelText('Username'), 'manager2')
    await user.type(fields.password(), 'secret1')
    await user.click(screen.getByRole('radio', { name: 'Manager' }))
    expect(screen.getByRole('radio', { name: 'Manager' })).toHaveAccessibleDescription(
      'Sees every report, manages the machines and adds users.',
    )
    await user.click(fields.submit())

    expect(await screen.findByRole('status')).toHaveTextContent('Added manager2 as a manager.')
    expect(getDb().users.find((account) => account.username === 'manager2')).toMatchObject({ role: 'MANAGER' })
    // The choice goes back to the default too
    expect(screen.getByRole('radio', { name: 'Technician' })).toBeChecked()
  })

  it('checks the username and password before sending anything', async () => {
    const { user, fields } = openAddUser()
    const usersBefore = getDb().users.length

    await user.click(await screen.findByRole('button', { name: 'Add user' }))
    expect(fields.username()).toHaveAccessibleDescription(/^Enter a username\./)
    expect(fields.password()).toHaveAccessibleDescription(/^Enter a password\./)
    expect(fields.username()).toHaveAttribute('aria-invalid', 'true')
    expect(fields.username()).toHaveFocus()

    await user.type(fields.username(), 'tech 2')
    // Typing clears the field's message; submitting checks again
    expect(fields.username()).not.toHaveAttribute('aria-invalid')
    await user.type(fields.password(), 'short')
    await user.click(fields.submit())
    // The message says what's wrong; the hint after it gives the rule
    expect(fields.username()).toHaveAccessibleDescription(
      'No spaces. Use a dot, dash or underscore instead. 3 to 50 letters, digits, dots, dashes or underscores. They sign in with it.',
    )
    expect(fields.password()).toHaveAccessibleDescription(/^Too short: use at least 6 characters\./)

    for (const [typed, message] of [
      ['ab', 'Too short: use at least 3 characters.'],
      ['tëch@2', "“ë” and “@” aren't allowed."],
      ['tëch2', "“ë” isn't allowed."],
    ]) {
      await user.clear(fields.username())
      await user.type(fields.username(), typed)
      await user.click(fields.submit())
      expect(fields.username()).toHaveAccessibleDescription(expect.stringContaining(message))
    }

    await user.clear(fields.username())
    await user.type(fields.username(), 'tech2')
    await user.clear(fields.password())
    // 37 characters, but 74 bytes: over BCrypt's 72
    await user.type(fields.password(), 'é'.repeat(37))
    await user.click(fields.submit())
    expect(fields.username()).not.toHaveAttribute('aria-invalid')
    expect(fields.password()).toHaveAccessibleDescription(/^Too long: at most 72/)
    expect(fields.password()).toHaveFocus()

    expect(getDb().users).toHaveLength(usersBefore)
  })

  it('shows a taken username under the field and keeps what was typed', async () => {
    const { user, fields } = openAddUser()

    await user.type(await screen.findByLabelText('Username'), 'tech1')
    await user.type(fields.password(), 'secret1')
    await user.click(fields.submit())

    expect(await screen.findByText('Username tech1 is already taken.')).toHaveClass('field-error')
    expect(fields.username()).toHaveAttribute('aria-invalid', 'true')
    expect(fields.username()).toHaveFocus()
    expect(fields.password()).toHaveValue('secret1')
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  it('shows other failures above the form, and lets the manager send again', async () => {
    let calls = 0
    server.use(
      http.post(
        `${S1_URL}/auth/users`,
        cors(() => {
          calls += 1
          if (calls === 1) return HttpResponse.json({ message: 'Database unavailable' }, { status: 503 })
          if (calls === 2) return HttpResponse.error()
          return undefined
        }),
      ),
    )
    const { user, fields } = openAddUser()

    await user.type(await screen.findByLabelText('Username'), 'tech2')
    await user.type(fields.password(), 'secret1')
    await user.click(fields.submit())
    expect(await screen.findByRole('alert')).toHaveTextContent('Database unavailable.')
    expect(fields.submit()).toBeEnabled()

    await user.click(fields.submit())
    expect(await screen.findByText(/Can't reach the server/)).toBeInTheDocument()
    expect(fields.username()).toHaveValue('tech2')

    await user.click(fields.submit())
    expect(await screen.findByRole('status')).toHaveTextContent('Added tech2')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('shows and hides the password', async () => {
    const { user, fields } = openAddUser()

    await user.type(await screen.findByLabelText('Username'), 'tech2')
    await user.type(fields.password(), 'secret1')
    expect(fields.password()).toHaveAttribute('type', 'password')

    await user.click(screen.getByRole('button', { name: 'Show password' }))
    expect(fields.password()).toHaveAttribute('type', 'text')
    expect(fields.password()).toHaveValue('secret1')

    await user.click(screen.getByRole('button', { name: 'Hide password' }))
    expect(fields.password()).toHaveAttribute('type', 'password')
  })

  it('is in the managers’ menu, and selected there', async () => {
    openAddUser()
    const nav = await screen.findByRole('navigation')
    expect(within(nav).getByRole('link', { name: 'Add user' })).toHaveAttribute('aria-current', 'page')
  })
})
