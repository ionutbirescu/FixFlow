import { Link } from 'react-router'
import type { MachineDto } from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { EmptyState, Loading, LoadError } from '../components/PageStates'
import { DueBadge } from '../components/MachineBadges'
import { formatDate } from '../format'
import { useFlash } from '../hooks/useFlash'
import { useMachineHistory } from '../hooks/useMachineHistory'
import { useMachines } from '../hooks/useMachines'
import { serviceSchedule } from '../schedule'

/** Every machine, by name, with when its next preventive service is due. Managers can add one from here. */
export function MachinesPage() {
  const { session } = useAuth()
  const machines = useMachines()
  const notice = useFlash()
  const isManager = session?.role === 'MANAGER'

  return (
    <section>
      <div className="page-head">
        <div>
          <h1>Machines</h1>
          <p className="muted">Every machine in the plant, and when its next preventive service is due.</p>
        </div>
        {isManager && (
          <Link className="button button-primary" to="/machines/new">
            Add machine
          </Link>
        )}
      </div>

      {notice && (
        <p className="notice" role="status">
          {notice}
        </p>
      )}

      {machines.status === 'loading' && <Loading>Loading the machines…</Loading>}
      {machines.status === 'error' && <LoadError message={machines.message} onRetry={machines.retry} />}
      {machines.status === 'ready' && machines.machines.length === 0 && (
        <EmptyState
          title="No machines yet"
          action={
            isManager && (
              <Link className="button button-primary" to="/machines/new">
                Add the first machine
              </Link>
            )
          }
        >
          {isManager
            ? 'Add the machines in the plant, and the team can report faults on them.'
            : 'A manager adds the machines in the plant. Then you can report faults on them.'}
        </EmptyState>
      )}
      {machines.status === 'ready' && machines.machines.length > 0 && (
        <table className="data-table machine-table">
          <thead>
            <tr>
              <th scope="col">Machine</th>
              <th scope="col">Model</th>
              <th scope="col">Location</th>
              <th scope="col">Service every</th>
              <th scope="col">Next service</th>
            </tr>
          </thead>
          <tbody>
            {machines.machines.map((machine) => (
              <MachineRow key={machine.id} machine={machine} />
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}

/** One machine. Its own history request tells when the next service is due. */
function MachineRow({ machine }: { machine: MachineDto }) {
  const history = useMachineHistory(machine.id)
  const schedule = history.status === 'ready' ? serviceSchedule(machine, history.events) : null

  return (
    <tr>
      <td className="cell-main">
        <Link className="row-link" to={`/machines/${machine.id}`}>
          {machine.name}
        </Link>
      </td>
      <td>{machine.model}</td>
      <td>{machine.location}</td>
      <td>{machine.serviceIntervalDays} days</td>
      <td className="cell-due">
        {schedule ? (
          <span className="due">
            <time dateTime={schedule.due}>{formatDate(schedule.due)}</time>
            <DueBadge schedule={schedule} />
          </span>
        ) : history.status === 'loading' ? (
          '…'
        ) : (
          <span className="muted">Unknown</span>
        )}
      </td>
    </tr>
  )
}
