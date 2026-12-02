// Readable names for the schemas in openapi.yaml. schema.gen.ts is generated from the spec by
// `npm run gen:api`; never edit it by hand. CI fails when it is out of date.
import type { components, operations } from './schema.gen'

type Schemas = components['schemas']

export type Role = Schemas['Role']
export type ReportStatus = Schemas['ReportStatus']
export type Severity = Schemas['Severity']
export type MaintenanceType = Schemas['MaintenanceType']

export type LoginRequest = Schemas['LoginRequest']
export type LoginResponse = Schemas['LoginResponse']
export type CreateUserRequest = Schemas['CreateUserRequest']
export type UserDto = Schemas['UserDto']

export type CreateReportResponse = Schemas['CreateReportResponse']
export type ReportSummaryDto = Schemas['ReportSummaryDto']
export type ReportSummaryPage = Schemas['ReportSummaryPage']
export type ReportDetailDto = Schemas['ReportDetailDto']
export type AiReportResult = Schemas['AiReportResult']

export type MachineRequest = Schemas['MachineRequest']
export type MachineDto = Schemas['MachineDto']
export type MaintenanceEventDto = Schemas['MaintenanceEventDto']

export type ErrorResponse = Schemas['ErrorResponse']

/** Query parameters of `GET /reports`, straight from the spec. */
export type ListReportsQuery = NonNullable<operations['listReports']['parameters']['query']>

/** Form fields of `POST /reports`. The spec types `image` as a string (binary); in the browser it is a File. */
export interface CreateReportInput {
  image: File
  machineId: string
  description: string
}

export const ROLES = ['TECHNICIAN', 'MANAGER'] as const satisfies readonly Role[]
export const REPORT_STATUSES = ['PENDING', 'DONE', 'FAILED'] as const satisfies readonly ReportStatus[]
/** From least to most urgent */
export const SEVERITIES = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'] as const satisfies readonly Severity[]

/** What `POST /reports` accepts as `image`: a JPG or PNG (else 415) of at most 10 MB (else 413). */
export const IMAGE_TYPES = ['image/jpeg', 'image/png'] as const
export const MAX_IMAGE_BYTES = 10 * 1024 * 1024

export const MAINTENANCE_TYPES = ['PREVENTIVE', 'CORRECTIVE', 'INSPECTION'] as const satisfies readonly MaintenanceType[]

/**
 * S1's limits on `MachineRequest`, beyond the spec's: name, model and location are at most 100 characters
 * (the database columns), and the service interval is 1 to 3650 days. Over them, S1 answers 400.
 */
export const MAX_MACHINE_TEXT_LENGTH = 100
export const MAX_SERVICE_INTERVAL_DAYS = 3650

/**
 * S1's rules for `CreateUserRequest`, beyond the spec's. The username, once trimmed, is 3 to 50 letters, digits, dots,
 * dashes or underscores. The password is at least 6 characters and at most 72 bytes in UTF-8, BCrypt's limit.
 * Otherwise S1 answers 400.
 */
export const USERNAME_PATTERN = /^[A-Za-z0-9._-]{3,50}$/
export const MIN_USERNAME_LENGTH = 3
export const MAX_USERNAME_LENGTH = 50
export const MIN_PASSWORD_LENGTH = 6
export const MAX_PASSWORD_BYTES = 72
