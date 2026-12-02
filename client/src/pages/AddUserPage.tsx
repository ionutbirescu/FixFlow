import { type FormEvent, useId, useRef, useState } from 'react'
import { createUser } from '../api/auth'
import { errorMessage, isApiError } from '../api/errors'
import {
  MAX_PASSWORD_BYTES,
  MAX_USERNAME_LENGTH,
  MIN_PASSWORD_LENGTH,
  MIN_USERNAME_LENGTH,
  ROLES,
  type Role,
  type UserDto,
  USERNAME_PATTERN,
} from '../api/types'
import { ROLE_LABELS } from '../auth/roles'
import { sentence } from '../format'

/** What each role can do, under its choice */
const ROLE_HINTS: Record<Role, string> = {
  TECHNICIAN: 'Reports faults and follows their own reports.',
  MANAGER: 'Sees every report, manages the machines and adds users.',
}

type Field = 'username' | 'password'
type FieldErrors = Partial<Record<Field, string>>

/**
 * What S1 would refuse with 400, in the user's words. The hint under each field already gives the rule, so the
 * message says what's wrong with this value. `username` is already trimmed, as S1 does.
 */
function checkNewUser(username: string, password: string): FieldErrors {
  const errors: FieldErrors = {}
  const usernameProblem = checkUsername(username)
  if (usernameProblem) errors.username = usernameProblem
  if (!password) {
    errors.password = 'Enter a password.'
  } else if (password.length < MIN_PASSWORD_LENGTH) {
    errors.password = `Too short: use at least ${MIN_PASSWORD_LENGTH} characters.`
  } else if (new TextEncoder().encode(password).length > MAX_PASSWORD_BYTES) {
    errors.password = `Too long: at most ${MAX_PASSWORD_BYTES} plain letters and digits, fewer with accents or emoji.`
  }
  return errors
}

function checkUsername(username: string): string | undefined {
  if (!username) return 'Enter a username.'
  if (USERNAME_PATTERN.test(username)) return undefined
  if (/\s/.test(username)) return 'No spaces. Use a dot, dash or underscore instead.'
  // Each character S1 won't take, once, as typed
  const refused = [...new Set(username.replace(/[A-Za-z0-9._-]/g, ''))].slice(0, 3).map((char) => `“${char}”`)
  if (refused.length > 0) {
    const list = refused.length === 1 ? refused[0] : `${refused.slice(0, -1).join(', ')} and ${refused.at(-1)}`
    return `${list} ${refused.length === 1 ? "isn't" : "aren't"} allowed. Use letters without accents, digits, dots, dashes or underscores.`
  }
  return username.length < MIN_USERNAME_LENGTH
    ? `Too short: use at least ${MIN_USERNAME_LENGTH} characters.`
    : `Too long: use at most ${MAX_USERNAME_LENGTH} characters.`
}

/**
 * `/users/new` (managers): creates a sign-in for a technician or a manager (`POST /auth/users` on S1). There's no
 * list of users to go to afterwards, so the form empties and stays, ready for the next one.
 */
export function AddUserPage() {
  const id = useId()
  const usernameInput = useRef<HTMLInputElement>(null)
  const passwordInput = useRef<HTMLInputElement>(null)
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [error, setError] = useState<string | null>(null)
  const [added, setAdded] = useState<UserDto | null>(null)
  const [saving, setSaving] = useState(false)
  const [showPassword, setShowPassword] = useState(false)

  function focusField(field: Field) {
    const input = field === 'username' ? usernameInput.current : passwordInput.current
    input?.focus()
  }

  /** Editing a field clears its message */
  function clearFieldError(field: Field) {
    if (fieldErrors[field]) setFieldErrors((errors) => ({ ...errors, [field]: undefined }))
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const data = new FormData(form)
    const username = String(data.get('username') ?? '').trim()
    const password = String(data.get('password') ?? '')
    const role = data.get('role') === 'MANAGER' ? 'MANAGER' : 'TECHNICIAN'

    const found = checkNewUser(username, password)
    setFieldErrors(found)
    setError(null)
    setAdded(null)
    if (found.username || found.password) {
      focusField(found.username ? 'username' : 'password')
      return
    }

    setSaving(true)
    try {
      const user = await createUser({ username, password, role })
      form.reset()
      setShowPassword(false)
      setAdded(user)
      focusField('username')
    } catch (err) {
      if (isApiError(err, 409)) {
        setFieldErrors({ username: sentence(errorMessage(err, `Username ${username} is already taken`)) })
        focusField('username')
      } else {
        setError(errorMessage(err, "Couldn't add the user. Try again."))
      }
    } finally {
      setSaving(false)
    }
  }

  const usernameHint = `${id}-username-hint`
  const usernameError = `${id}-username-error`
  const passwordHint = `${id}-password-hint`
  const passwordError = `${id}-password-error`

  return (
    <section>
      <h1>Add user</h1>
      <p className="muted">
        Create a sign-in for a technician or a manager. FixFlow doesn't email anyone, so pass the username and password
        on yourself.
      </p>

      {/* Our own checks, with a message under each field, instead of the browser's bubbles */}
      <form className="user-form" onSubmit={handleSubmit} noValidate>
        {added && (
          <p className="notice" role="status">
            Added <strong>{added.username}</strong> as a {ROLE_LABELS[added.role].toLowerCase()}. They can sign in now
            with the password you set.
          </p>
        )}
        {error && (
          <p className="notice notice-error" role="alert">
            {sentence(error)}
          </p>
        )}

        <div className="field">
          <label htmlFor={`${id}-username`}>Username</label>
          <input
            ref={usernameInput}
            id={`${id}-username`}
            name="username"
            required
            maxLength={MAX_USERNAME_LENGTH}
            placeholder="tech2"
            autoComplete="off"
            autoCapitalize="none"
            spellCheck={false}
            onChange={() => clearFieldError('username')}
            aria-describedby={fieldErrors.username ? `${usernameError} ${usernameHint}` : usernameHint}
            aria-invalid={fieldErrors.username ? true : undefined}
          />
          <small id={usernameHint} className="field-hint">
            {MIN_USERNAME_LENGTH} to {MAX_USERNAME_LENGTH} letters, digits, dots, dashes or underscores. They sign
            in with it.
          </small>
          {fieldErrors.username && (
            <small id={usernameError} className="field-error" role="alert">
              {fieldErrors.username}
            </small>
          )}
        </div>

        <div className="field">
          <label htmlFor={`${id}-password`}>Password</label>
          <div className="input-with-button">
            <input
              ref={passwordInput}
              id={`${id}-password`}
              name="password"
              type={showPassword ? 'text' : 'password'}
              required
              autoComplete="new-password"
              autoCapitalize="none"
              spellCheck={false}
              onChange={() => clearFieldError('password')}
              aria-describedby={fieldErrors.password ? `${passwordError} ${passwordHint}` : passwordHint}
              aria-invalid={fieldErrors.password ? true : undefined}
            />
            <button
              className="button"
              type="button"
              onClick={() => setShowPassword((shown) => !shown)}
              aria-label={showPassword ? 'Hide password' : 'Show password'}
              aria-controls={`${id}-password`}
            >
              {showPassword ? 'Hide' : 'Show'}
            </button>
          </div>
          <small id={passwordHint} className="field-hint">
            At least {MIN_PASSWORD_LENGTH} characters.
          </small>
          {fieldErrors.password && (
            <small id={passwordError} className="field-error" role="alert">
              {fieldErrors.password}
            </small>
          )}
        </div>

        <fieldset className="field">
          <legend>Role</legend>
          <div className="role-choices">
            {ROLES.map((role) => (
              <label key={role} className="role-choice" data-role={role}>
                <input
                  type="radio"
                  name="role"
                  value={role}
                  defaultChecked={role === 'TECHNICIAN'}
                  aria-labelledby={`${id}-${role}`}
                  aria-describedby={`${id}-${role}-hint`}
                />
                <span id={`${id}-${role}`} className="role-choice-name">
                  {ROLE_LABELS[role]}
                </span>
                <small id={`${id}-${role}-hint`} className="role-choice-hint">
                  {ROLE_HINTS[role]}
                </small>
              </label>
            ))}
          </div>
        </fieldset>

        <div className="form-actions">
          <button className="button button-primary" type="submit" disabled={saving}>
            {saving ? 'Adding…' : 'Add user'}
          </button>
        </div>
      </form>
    </section>
  )
}
