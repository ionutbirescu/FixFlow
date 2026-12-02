import { Navigate, type RouteObject } from 'react-router'
import { RequireAuth, RequireRole } from './auth/guards'
import { MANAGER_ONLY } from './auth/roles'
import { AppLayout } from './components/AppLayout'
import { ErrorPage } from './pages/ErrorPage'
import { LoginPage } from './pages/LoginPage'
import { EditMachinePage, NewMachinePage } from './pages/MachineFormPage'
import { MachinePage } from './pages/MachinePage'
import { MachinesPage } from './pages/MachinesPage'
import { NewReportPage } from './pages/NewReportPage'
import { NotFoundPage } from './pages/NotFoundPage'
import { PlaceholderPage } from './pages/PlaceholderPage'
import { ReportPage } from './pages/ReportPage'
import { ReportsPage } from './pages/ReportsPage'

// Every page, and who may open it. App.tsx serves these with a browser router; the tests use a memory router.
export const routes: RouteObject[] = [
  {
    errorElement: <ErrorPage />,
    children: [
      { path: '/login', element: <LoginPage /> },
      {
        // Any signed-in user
        element: <RequireAuth />,
        children: [
          {
            element: <AppLayout />,
            children: [
              {
                // A page that crashes shows the error inside the frame, so the menu still works
                errorElement: <ErrorPage framed />,
                children: [
                  { index: true, element: <Navigate to="/reports" replace /> },
                  { path: 'reports', element: <ReportsPage /> },
                  { path: 'reports/new', element: <NewReportPage /> },
                  { path: 'reports/:id', element: <ReportPage /> },
                  { path: 'machines', element: <MachinesPage /> },
                  { path: 'machines/:id', element: <MachinePage /> },
                  {
                    // Managers only
                    element: <RequireRole roles={MANAGER_ONLY} />,
                    children: [
                      { path: 'machines/new', element: <NewMachinePage /> },
                      { path: 'machines/:id/edit', element: <EditMachinePage /> },
                      {
                        path: 'users/new',
                        element: (
                          <PlaceholderPage title="Add user">Create a technician or manager account.</PlaceholderPage>
                        ),
                      },
                    ],
                  },
                  { path: '*', element: <NotFoundPage /> },
                ],
              },
            ],
          },
        ],
      },
    ],
  },
]
