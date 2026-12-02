import { type ChangeEvent, useCallback, useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { errorMessage } from '../api/errors'
import { listReports, POLL_INTERVAL_MS } from '../api/reports'
import { type ListReportsQuery, REPORT_STATUSES, type ReportStatus, type ReportSummaryPage } from '../api/types'
import { useAuth } from '../auth/AuthContext'
import { EmptyState, Loading, LoadError } from '../components/PageStates'
import { Pagination } from '../components/Pagination'
import { SeverityBadge, StatusBadge } from '../components/ReportBadges'
import { formatDateTime } from '../format'
import { useMachines } from '../hooks/useMachines'

export const PAGE_SIZE = 10

const STATUS_OPTIONS: Record<ReportStatus, string> = { PENDING: 'Pending', DONE: 'Done', FAILED: 'Failed' }
const DATE = /^\d{4}-\d{2}-\d{2}$/
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

/** The filters, as they are in the URL: `?status=DONE&machine=<id>&from=2026-11-01&to=2026-11-30&page=2` */
interface Filters {
  status: ReportStatus | ''
  machine: string
  /** First and last day to include (ISO dates, in the user's time zone), or '' */
  from: string
  to: string
  /** From 1 */
  page: number
}

/**
 * The reports, newest first (`GET /reports` on S2): technicians see their own, managers everyone's. The
 * filters and the page live in the URL, so a filtered list can be bookmarked and survives Back and reloads.
 */
export function ReportsPage() {
  const { session } = useAuth()
  const [params, setParams] = useSearchParams()
  const filters = readFilters(params)
  const { page, error, loading, retry } = useReportPage(toQuery(filters))
  const machines = useMachines()
  const machineNames = new Map<string, string>(
    machines.status === 'ready' ? machines.machines.map((machine) => [machine.id, machine.name]) : [],
  )
  const filtered = Boolean(filters.status || filters.machine || filters.from || filters.to)

  /** Changes one filter and goes back to the first page. Replaces the history entry, so Back leaves the list. */
  function setFilter(name: 'status' | 'machine' | 'from' | 'to', value: string) {
    const next = new URLSearchParams(params)
    if (value) next.set(name, value)
    else next.delete(name)
    next.delete('page')
    setParams(next, { replace: true })
  }

  const onChange = (name: 'status' | 'machine' | 'from' | 'to') => (event: ChangeEvent<HTMLSelectElement | HTMLInputElement>) =>
    setFilter(name, event.currentTarget.value)

  function pageLink(number: number): string {
    const next = new URLSearchParams(params)
    if (number > 1) next.set('page', String(number))
    else next.delete('page')
    const search = next.toString()
    return search ? `/reports?${search}` : '/reports'
  }

  return (
    <section>
      <div className="page-head">
        <div>
          <h1>Reports</h1>
          <p className="muted">
            {session?.role === 'MANAGER' ? "Everyone's reports, newest first." : 'Your reports, newest first.'}
          </p>
        </div>
        <Link className="button button-primary" to="/reports/new">
          New report
        </Link>
      </div>

      <form className="filters" aria-label="Filters" onSubmit={(event) => event.preventDefault()}>
        <label className="field">
          <span>Status</span>
          <select value={filters.status} onChange={onChange('status')}>
            <option value="">Any status</option>
            {REPORT_STATUSES.map((status) => (
              <option key={status} value={status}>
                {STATUS_OPTIONS[status]}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          <span>Machine</span>
          <select value={filters.machine} onChange={onChange('machine')}>
            <option value="">Any machine</option>
            {machines.status === 'ready' &&
              machines.machines.map((machine) => (
                <option key={machine.id} value={machine.id}>
                  {machine.name}
                </option>
              ))}
          </select>
        </label>
        <label className="field">
          <span>From</span>
          <input type="date" value={filters.from} max={filters.to || undefined} onChange={onChange('from')} />
        </label>
        <label className="field">
          <span>To</span>
          <input type="date" value={filters.to} min={filters.from || undefined} onChange={onChange('to')} />
        </label>
        {filtered && (
          <button className="button button-small filters-clear" type="button" onClick={() => setParams({}, { replace: true })}>
            Clear filters
          </button>
        )}
      </form>

      {error && <LoadError message={error} onRetry={retry} />}

      {!page ? (
        !error && <Loading>Loading the reports…</Loading>
      ) : page.content.length === 0 ? (
        <EmptyList page={page} filtered={filtered} lastPage={pageLink(page.totalPages)} />
      ) : (
        <div className="list-results" aria-busy={loading}>
          <p className="list-count muted" role="status">
            {page.totalPages <= 1
              ? page.totalElements === 1
                ? '1 report'
                : `${page.totalElements} reports`
              : `${page.page * page.size + 1}–${page.page * page.size + page.content.length} of ${page.totalElements} reports`}
          </p>
          <table className="data-table report-table">
            <thead>
              <tr>
                <th scope="col">Report</th>
                <th scope="col">Machine</th>
                <th scope="col">Submitted</th>
                <th scope="col">Status</th>
                <th scope="col">Severity</th>
              </tr>
            </thead>
            <tbody>
              {page.content.map((report) => (
                <tr key={report.id}>
                  <td className="cell-main">
                    {/* Stretched over the whole row by CSS, so the row is one big link */}
                    <Link className="row-link" to={`/reports/${report.id}`}>
                      {report.description}
                    </Link>
                  </td>
                  <td className="cell-machine">
                    {machineNames.get(report.machineId) ?? (machines.status === 'loading' ? '…' : 'Unknown machine')}
                  </td>
                  <td className="cell-date">
                    <time dateTime={report.createdAt}>{formatDateTime(report.createdAt)}</time>
                  </td>
                  <td className="cell-status">
                    <StatusBadge status={report.status} />
                  </td>
                  <td className="cell-severity">
                    {report.severity ? (
                      <SeverityBadge severity={report.severity} />
                    ) : (
                      <span className="muted">
                        <span aria-hidden="true">—</span>
                        <span className="visually-hidden">None</span>
                      </span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <Pagination page={page.page + 1} totalPages={page.totalPages} linkTo={pageLink} />
        </div>
      )}
    </section>
  )
}

function EmptyList({ page, filtered, lastPage }: { page: ReportSummaryPage; filtered: boolean; lastPage: string }) {
  if (page.totalElements > 0) {
    // ?page= past the end, e.g. from an old link
    return (
      <EmptyState
        title={`There's no page ${page.page + 1}`}
        action={
          <Link className="button" to={lastPage}>
            Go to page {page.totalPages}
          </Link>
        }
      >
        {page.totalPages === 1 ? 'All the reports fit on one page.' : `The reports fit on ${page.totalPages} pages.`}
      </EmptyState>
    )
  }
  if (filtered) {
    // "Clear filters" is right above, next to the filters
    return (
      <EmptyState title="No matching reports">
        No report matches these filters. Try a wider range of days, another status or another machine.
      </EmptyState>
    )
  }
  return (
    <EmptyState
      title="No reports yet"
      action={
        <Link className="button button-primary" to="/reports/new">
          Report a fault
        </Link>
      }
    >
      Photograph a faulty machine and describe it. The AI suggests what to do, and the report shows up here.
    </EmptyState>
  )
}

function readFilters(params: URLSearchParams): Filters {
  const status = params.get('status') ?? ''
  const machine = params.get('machine') ?? ''
  const from = params.get('from') ?? ''
  const to = params.get('to') ?? ''
  const page = Number(params.get('page') ?? '1')
  // Anything malformed (an old or hand-edited link) is ignored rather than sent to S2, which would answer 400
  return {
    status: REPORT_STATUSES.includes(status as ReportStatus) ? (status as ReportStatus) : '',
    machine: UUID.test(machine) ? machine : '',
    from: DATE.test(from) ? from : '',
    to: DATE.test(to) ? to : '',
    page: Number.isInteger(page) && page >= 1 ? page : 1,
  }
}

function toQuery({ status, machine, from, to, page }: Filters): ListReportsQuery {
  return {
    ...(status && { status }),
    ...(machine && { machineId: machine }),
    // The days are local: from the start of `from` up to (not including) the start of the day after `to`
    ...(from && { from: startOfDay(from, 0).toISOString() }),
    ...(to && { to: startOfDay(to, 1).toISOString() }),
    page: page - 1,
    size: PAGE_SIZE,
  }
}

function startOfDay(date: string, plusDays: number): Date {
  const [year, month, day] = date.split('-').map(Number)
  return new Date(year, month - 1, day + plusDays)
}

/**
 * One page of reports. While a page has a PENDING report, it is read again every 3 s, so the list shows the
 * AI's result without a reload. While the next page or filter loads, the last page stays on screen.
 */
function useReportPage(query: ListReportsQuery) {
  const key = JSON.stringify(query)
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState<{ key: string; page: ReportSummaryPage | null; error: string | null }>({
    key: '',
    page: null,
    error: null,
  })

  useEffect(() => {
    const controller = new AbortController()
    let timer: ReturnType<typeof setTimeout> | undefined

    async function load() {
      try {
        const page = await listReports(JSON.parse(key) as ListReportsQuery, { signal: controller.signal })
        setState({ key, page, error: null })
        if (page.content.some((report) => report.status === 'PENDING')) timer = setTimeout(load, POLL_INTERVAL_MS)
      } catch (error) {
        if (controller.signal.aborted) return
        setState((previous) => ({ ...previous, key, error: errorMessage(error, "Couldn't load the reports.") }))
      }
    }

    void load()
    return () => {
      controller.abort()
      clearTimeout(timer)
    }
  }, [key, attempt])

  const retry = useCallback(() => {
    setState((previous) => ({ ...previous, error: null }))
    setAttempt((count) => count + 1)
  }, [])
  return { page: state.page, error: state.error, loading: state.key !== key, retry }
}
