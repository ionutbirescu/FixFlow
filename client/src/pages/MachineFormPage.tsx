import { type FormEvent, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { errorMessage, isApiError } from '../api/errors'
import { createMachine, deleteMachine, updateMachine } from '../api/machines'
import { MAX_MACHINE_TEXT_LENGTH, MAX_SERVICE_INTERVAL_DAYS, type MachineDto, type MachineRequest } from '../api/types'
import { LoadError } from '../components/LoadError'
import { sentence } from '../format'
import { flash } from '../hooks/useFlash'
import { useMachines } from '../hooks/useMachines'
import { MachineNotFound } from './MachinePage'

/** `/machines/new` (managers): add a machine, then open its page. */
export function NewMachinePage() {
  return (
    <section>
      <h1>Add machine</h1>
      <p className="muted">It shows up in the machine list and can be reported on right away.</p>
      <MachineForm />
    </section>
  )
}

/** `/machines/:id/edit` (managers): change a machine's details, or delete it. */
export function EditMachinePage() {
  const { id = '' } = useParams()
  const machines = useMachines()

  if (machines.status === 'loading') {
    return (
      <p className="muted" role="status">
        Loading the machine…
      </p>
    )
  }
  if (machines.status === 'error') {
    return (
      <section>
        <h1>Edit machine</h1>
        <LoadError message={machines.message} onRetry={machines.retry} />
      </section>
    )
  }
  const machine = machines.machines.find((candidate) => candidate.id === id)
  if (!machine) return <MachineNotFound />

  return (
    <section>
      <h1>Edit machine</h1>
      <p className="muted">{machine.name}</p>
      <MachineForm key={machine.id} machine={machine} />
      <DeleteMachine machine={machine} />
    </section>
  )
}

/** Adds a machine (`POST /machines`), or saves `machine` (`PUT /machines/{id}`), then opens its page. */
function MachineForm({ machine }: { machine?: MachineDto }) {
  const navigate = useNavigate()
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const text = (name: string) => String(form.get(name) ?? '').trim()
    const request: MachineRequest = {
      name: text('name'),
      model: text('model'),
      location: text('location'),
      installedAt: text('installedAt'),
      serviceIntervalDays: Number(text('serviceIntervalDays')),
    }
    // The browser checks the rest; spaces alone pass `required`
    if (!request.name || !request.model || !request.location) {
      setError('Fill in the name, model and location.')
      return
    }

    setSaving(true)
    setError(null)
    try {
      const saved = machine ? await updateMachine(machine.id, request) : await createMachine(request)
      navigate(`/machines/${saved.id}`, { state: flash(machine ? 'Saved your changes.' : `Added ${saved.name}.`) })
    } catch (err) {
      setError(
        isApiError(err, 404)
          ? 'This machine no longer exists. Someone may have deleted it.'
          : errorMessage(err, "Couldn't save the machine. Try again."),
      )
      setSaving(false)
    }
  }

  return (
    <form className="machine-form" onSubmit={handleSubmit}>
      {error && (
        <p className="notice notice-error" role="alert">
          {sentence(error)}
        </p>
      )}

      <label className="field">
        <span>Name</span>
        <input
          name="name"
          required
          maxLength={MAX_MACHINE_TEXT_LENGTH}
          defaultValue={machine?.name}
          placeholder="CNC Lathe 06"
          autoComplete="off"
        />
      </label>
      <label className="field">
        <span>Model</span>
        <input
          name="model"
          required
          maxLength={MAX_MACHINE_TEXT_LENGTH}
          defaultValue={machine?.model}
          placeholder="Haas ST-20"
          autoComplete="off"
        />
      </label>
      <label className="field">
        <span>Location</span>
        <input
          name="location"
          required
          maxLength={MAX_MACHINE_TEXT_LENGTH}
          defaultValue={machine?.location}
          placeholder="Hall A"
          autoComplete="off"
        />
      </label>
      <div className="field-row">
        <label className="field">
          <span>Installed on</span>
          <input name="installedAt" type="date" required defaultValue={machine?.installedAt} />
        </label>
        <label className="field">
          <span>Service every (days)</span>
          <input
            name="serviceIntervalDays"
            type="number"
            required
            min={1}
            max={MAX_SERVICE_INTERVAL_DAYS}
            step={1}
            inputMode="numeric"
            defaultValue={machine?.serviceIntervalDays}
            placeholder="90"
          />
        </label>
      </div>

      <div className="form-actions">
        <button className="button button-primary" type="submit" disabled={saving}>
          {saving ? 'Saving…' : machine ? 'Save changes' : 'Add machine'}
        </button>
        <Link className="button" to={machine ? `/machines/${machine.id}` : '/machines'}>
          Cancel
        </Link>
      </div>
    </form>
  )
}

/**
 * `DELETE /machines/{id}`, after the manager confirms. S1 refuses with 409 while the machine has reports;
 * its message says so, and the machine stays.
 */
function DeleteMachine({ machine }: { machine: MachineDto }) {
  const navigate = useNavigate()
  const [confirming, setConfirming] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleDelete() {
    setDeleting(true)
    setError(null)
    try {
      await deleteMachine(machine.id)
      navigate('/machines', { state: flash(`Deleted ${machine.name}.`) })
    } catch (err) {
      setError(
        isApiError(err, 404)
          ? 'This machine was already deleted.'
          : errorMessage(err, "Couldn't delete the machine. Try again."),
      )
      setDeleting(false)
      setConfirming(false)
    }
  }

  return (
    <section className="danger-zone" aria-labelledby="delete-machine">
      <h2 id="delete-machine">Delete machine</h2>
      <p className="muted">
        Deleting a machine also deletes its maintenance history. A machine that has reports can't be deleted.
      </p>
      {error && (
        <p className="notice notice-error" role="alert">
          {sentence(error)}
        </p>
      )}
      {confirming ? (
        <div className="notice notice-error notice-row">
          <span>
            Delete <strong>{machine.name}</strong> and its maintenance history? This can't be undone.
          </span>
          <span className="form-actions">
            <button className="button button-small button-danger" type="button" onClick={handleDelete} disabled={deleting}>
              {deleting ? 'Deleting…' : 'Delete'}
            </button>
            {/* The safe choice has the focus */}
            <button
              className="button button-small"
              type="button"
              onClick={() => setConfirming(false)}
              disabled={deleting}
              autoFocus
            >
              Keep it
            </button>
          </span>
        </div>
      ) : (
        <button
          className="button button-danger"
          type="button"
          onClick={() => {
            setError(null)
            setConfirming(true)
          }}
        >
          Delete machine
        </button>
      )}
    </section>
  )
}
