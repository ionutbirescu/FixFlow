import { Link, useParams } from 'react-router'
import type { MachineDto } from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { EmptyState, Loading, LoadError } from '../components/PageStates'
import { DueBadge, MaintenanceTypeBadge } from '../components/MachineBadges'
import { formatDate, formatDay } from '../format'
import { useFlash } from '../hooks/useFlash'
import { useMachineHistory } from '../hooks/useMachineHistory'
import { useMachines } from '../hooks/useMachines'
import { serviceSchedule } from '../schedule'

/** One machine: its details, when the next service is due, and its maintenance history. */
export function MachinePage() {
  const { id = '' } = useParams()
  return <MachineView key={id} id={id} />
}

function MachineView({ id }: { id: string }) {
  const machines = useMachines()
  const notice = useFlash()

  if (machines.status === 'loading') {
    return <Loading>Loading the machine…</Loading>
  }
  if (machines.status === 'error') {
    return (
      <section>
        <h1>Machine</h1>
        <LoadError message={machines.message} onRetry={machines.retry} />
      </section>
    )
  }
  // S2 has no endpoint for one machine, so it comes from the list
  const machine = machines.machines.find((candidate) => candidate.id === id)
  if (!machine) return <MachineNotFound />
  return <MachineDetail machine={machine} notice={notice} />
}

function MachineDetail({ machine, notice }: { machine: MachineDto; notice: string | null }) {
  const { session } = useAuth()
  const history = useMachineHistory(machine.id)
  const schedule = history.status === 'ready' ? serviceSchedule(machine, history.events) : null

  return (
    <article>
      <div className="page-head">
        <div>
          <h1>{machine.name}</h1>
          <p className="muted">
            {machine.model} · {machine.location}
          </p>
        </div>
        <div className="page-actions">
          <Link className="button button-primary" to={`/reports/new?machine=${machine.id}`}>
            Report a fault
          </Link>
          {session?.role === 'MANAGER' && (
            <Link className="button" to={`/machines/${machine.id}/edit`}>
              Edit
            </Link>
          )}
        </div>
      </div>

      {notice && (
        <p className="notice" role="status">
          {notice}
        </p>
      )}

      <dl className="facts">
        <div>
          <dt>Installed</dt>
          <dd>
            <time dateTime={machine.installedAt}>{formatDate(machine.installedAt)}</time>
          </dd>
        </div>
        <div>
          <dt>Service every</dt>
          <dd>{machine.serviceIntervalDays} days</dd>
        </div>
        <div>
          <dt>Last service</dt>
          <dd>
            {!schedule ? '…' : schedule.lastService ? <time dateTime={schedule.lastService}>{formatDate(schedule.lastService)}</time> : 'None yet'}
          </dd>
        </div>
        <div>
          <dt>Next service</dt>
          <dd>
            {schedule ? (
              <span className="due">
                <time dateTime={schedule.due}>{formatDate(schedule.due)}</time>
                <DueBadge schedule={schedule} />
              </span>
            ) : (
              '…'
            )}
          </dd>
        </div>
      </dl>

      <section>
        <div className="section-head">
          <h2>Maintenance history</h2>
          <Link to={`/reports?machine=${machine.id}`}>Reports for this machine</Link>
        </div>
        {history.status === 'loading' && <Loading>Loading the history…</Loading>}
        {history.status === 'error' && <LoadError message={history.message} onRetry={history.retry} />}
        {history.status === 'not-found' && (
          <EmptyState title="Machine deleted" action={<Link to="/machines">Back to machines</Link>}>
            Someone deleted this machine while you were looking at it.
          </EmptyState>
        )}
        {history.status === 'ready' && history.events.length === 0 && (
          <EmptyState title="No maintenance logged yet">
            Until the first preventive service, the next one is counted from the installation day.
          </EmptyState>
        )}
        {history.status === 'ready' && history.events.length > 0 && (
          <table className="data-table history-table">
            <thead>
              <tr>
                <th scope="col">Date</th>
                <th scope="col">Type</th>
                <th scope="col">Work done</th>
                <th scope="col">By</th>
              </tr>
            </thead>
            <tbody>
              {history.events.map((event) => (
                <tr key={event.id}>
                  <td className="cell-date">
                    <time dateTime={event.performedAt}>{formatDay(event.performedAt)}</time>
                  </td>
                  <td>
                    <MaintenanceTypeBadge type={event.type} />
                  </td>
                  <td className="cell-main cell-wrap">{event.description}</td>
                  <td className="cell-by">{event.performedBy}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </article>
  )
}

export function MachineNotFound() {
  return (
    <section className="page-message">
      <h1>Machine not found</h1>
      <p>There's no machine at this address. It may have been deleted.</p>
      <Link className="button" to="/machines">
        Back to machines
      </Link>
    </section>
  )
}
