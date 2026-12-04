# RST API

Spring Boot API for the Right Sizing Tool.

## Requirements

- Java 21
- PostgreSQL 14+ (local install)

## Local development

### Database

Connect to local PostgreSQL. Host, port, database name, user and password
come from environment variables (local file: `.env`, gitignored). Copy
`.env.example` to `.env` and fill `DB_PASSWORD`. The JDBC URL is built in
`application.yml` as `jdbc:postgresql://${DB_HOST}:${DB_PORT}/${DB_NAME}`.

| Variable | Example |
| --- | --- |
| `DB_HOST` | `localhost` |
| `DB_PORT` | `5432` |
| `DB_NAME` | `rst` |
| `DB_USER` | `postgres` |
| `DB_PASSWORD` | local Postgres password |
| Dev identity CCGID | `ADMIN001` unless the SPA sends `X-Dev-Ccgid` |

Create database `rst` if needed. This project does **not** use Docker Compose / Testcontainers.

### Run API

```sh
# profile uat, registered UAT callback
./scripts/run-local-sso.sh

# profile uat, Dev Identity, Azure SSO off
./scripts/run-local.sh
```

IDE Run Configuration: leave Active profiles empty — `application.yml` already defaults to `uat`.

### Dev identity (simulate one user login)

`./scripts/run-local.sh` sets `APP_SECURITY_DEV_IDENTITY_OVERRIDE_ENABLED=true` on profile `uat`.
The person is chosen in the SPA, not in YAML.
Requests without a person default to `ADMIN001` / `ADMIN`.

```yaml
app:
  security:
    dev-identity:
      override-enabled: true
```

- URL: `?ccgid=S00813982&role=SUPERVISOR` (optional `&center=GBS%20CHINA%20INDIA`)
- Headers: `X-Dev-Ccgid`, `X-Dev-Role`, `X-Dev-Center`

Display name comes from the ACTIVE Daily Timesheet (or `Dev User <ccgid>`).
Identity is the CCGID only — no local `app_user` row. Keep the switch
`false` after SSO is connected.

- API: `http://localhost:8080/api/v1`
- Health: `http://localhost:8080/actuator/health`
- OpenAPI: `http://localhost:8080/v3/api-docs`
- Swagger UI: `http://localhost:8080/swagger-ui.html`

To connect `rst-web`, set `VITE_API_BASE_URL=http://localhost:8080` (or leave it empty and use the Vite `/api` proxy).

## Configuration

Runtime profiles are **dev**, **uat** (default, including this machine), **pre**, and **prod**.
JUnit uses `application-test.yml` only.

| Variable | Default | Purpose |
| --- | --- | --- |
| `DB_HOST` | `localhost` | PostgreSQL host |
| `DB_PORT` | `5432` | PostgreSQL port |
| `DB_NAME` | `rst` | Database name |
| `DB_USER` | `postgres` | Database user |
| `DB_PASSWORD` | empty | Database password; local `.env`, never commit |
| Entra tenant | `9d314297-75dc-4329-8f94-a66489b4b9bb` in `application.yml` | SSO and Graph; not an environment variable |
| `AZURE_CLIENT_ID` | empty | RST Azure app |
| `AZURE_CLIENT_SECRET` | empty | RST Azure secret; env only, never commit |
| `MS_GRAPH_CLIENT_ID` | empty | Graph application (client) id; env only, never commit |
| `MS_GRAPH_CLIENT_SECRET` | empty | Graph client secret; never commit |
| `FORECAST_ENABLED` | `true` | Enable forecast HTTP calls |
| `FORECAST_API_KEY` | empty | Shared with rst-forecast under the same name; sent as `X-API-Key`. Required in dev/uat/pre/prod |
| `MAIL_ENABLED` | `true` in runtime profiles | Send workflow / Timesheet-fail mail |

Host, SSO callback, `SSO_ENV`, cookie `secure`, forecast base URL
(`http://rst-forecast-svc.rightsizingtool-{dev,uat,pre,prd}.svc.cluster.local:8000`), and the Timesheet folder
Dev, UAT, Pre, and Prod read `4.RST/3.Production`.
SharePoint site, library, GBS Process list, mail from-address, and sync cron are fixed in `application.yml`.
`mail.redirect-to` is empty in the shared file. Dev, UAT, Pre, and Prod set it to `yanjiafelix@gmail.com`, so those environments send every message there and put the original recipient in the subject.

dev / uat / pre / prod authenticate with Azure authorization-code + HttpOnly session.
This machine uses profile `uat` as well. `./scripts/run-local-sso.sh` keeps the
registered callback `https://rightsizingtool-uat.cma-cgm.com/api/sso/callback`.
`./scripts/run-local.sh` turns on Dev Identity and leaves Azure SSO unloaded.
Do not put secrets in YAML.

## Architecture

Code is grouped by business capability. Each feature uses this dependency direction:

```text
api -> application -> domain/persistence
```

- `common`: ProblemDetail errors and shared paging.
- `config` / `security`: CORS, Dev Identity or Azure SSO session, OpenAPI, clock and principals.
- `identity`: application users.
- `graph`: Microsoft Graph client-credentials client for the Timesheet SharePoint library.
- `timesheet`: Daily org + Monthly KPI snapshots, Toolkit hierarchy, and Shared KPI candidates.
- `toolkit`: Supervisor CRUD and Agent dynamic Toolkit access.
- `exercise`: immutable Toolkit/Subtask/KPI/HC snapshots.
- `tms`: timing session state machine, persistence and REST API.

Controllers do not expose JPA entities. Public list endpoints use 1-based page numbers even though
Spring Data uses 0-based pages internally.

## Key endpoints

- `GET /api/v1/toolkits` — Toolkits available to the current principal
- `GET /api/v1/toolkits/managed` — Toolkits the current principal can manage
- `POST /api/v1/toolkits` and `GET|PUT|DELETE /api/v1/toolkits/{id}`
- `GET /api/v1/timesheet/active` — `{ org, kpi }` Daily and Monthly ACTIVE headers
- `GET /api/v1/timesheet/toolkit-hierarchy`
- `GET /api/v1/timesheet/shared-kpi-candidates` — Monthly KPI rows; `syncDate` is the Monthly date
- `GET|POST /api/v1/exercises`
- `GET /api/v1/exercises/{id}`
- `GET /api/v1/tms/summary`
- `GET /api/v1/tms/sessions/current`
- `GET /api/v1/tms/sessions`
- `GET /api/v1/tms/team/agents`
- `GET /api/v1/tms/team/sessions`
- `GET /api/v1/tms/team/sessions/{id}`
- `POST /api/v1/tms/sessions`
- `POST /api/v1/tms/sessions/{id}/pause`
- `POST /api/v1/tms/sessions/{id}/resume`
- `POST /api/v1/tms/sessions/{id}/end`
- `POST /api/v1/tms/sessions/{id}/discard`

The database and application enforce at most one `RUNNING` session per Agent. Multiple `PAUSED`
sessions are allowed; start and resume are blocked only while another session is already running.
Starting a session revalidates Agent access against ACTIVE Daily assignment
(`supervisor_position` + `pl3`). Existing sessions remain operable if the next
Daily snapshot changes access; their display fields are historical snapshots.
Discard is a state transition and never physically deletes TMS history.

Flyway V3 is incremental: V1/V2 remain unchanged. It adds Timesheet snapshots, permanent
Supervisor Position + PL3 Toolkit identity, Shared KPI selection, Exercise snapshots and the revised
TMS history model. Legacy demo Toolkit rows receive deterministic placeholder business keys so
existing V2 session foreign keys survive the upgrade. V49 replaces the raw
`timesheet_snapshot_row` with Daily org tables and a Monthly KPI table; each
`kind` (`DAILY` / `MONTHLY`) has its own ACTIVE `timesheet_sync_run`.

## Timesheet sync (dev / ops)

Daily and Monthly reports are two sources. Daily writes `timesheet_person`,
`timesheet_position`, and occupancies from every complete employee row.
Monthly writes `timesheet_scope`, `timesheet_assignment`, and Delivery HC
for Production + Productive rows whose PL3 is RST-applicable.
Each kind keeps one ACTIVE run; a failed run does not replace the previous
ACTIVE.

Automatic sync picks the file whose **name** has the latest business date
(`Daily Report of yyyyMMdd(GBS CHINA).xlsx` /
`Monthly Report of yyyyMM(GBS CHINA).xlsx`). Two files on the same date fail
with `AMBIGUOUS_SOURCE`. LTH uploads land in `{root}/Manual/Timesheet` and activate
immediately when valid; they do not pause the Quartz schedule.
An admin can start the same SharePoint pull from Source Data → Timesheet
(`POST /api/v1/timesheet/sync/sharepoint`). The request returns while each center
is still syncing, and the audit actor is the signed-in user. That start rebuilds
the newest file for every center even when the etag, content hash, or filename
date is older than the ACTIVE snapshot. The Quartz job still skips an unchanged
etag, unchanged content, and an older filename date. Only a Quartz failure sends
mail. A row that cannot be used is stored as an issue and left out of the result.
The run fails when the file itself is unreadable or nothing usable remains.
A monthly customer country that is already an active REF Customer Country name is kept.
Any other name is converted by Carrier plus Customer Country in `country.mapping.folder`.

Recurring sync uses Quartz when `timesheet.sync.daily.enabled` or
`timesheet.sync.monthly.enabled` is true. The uat profile turns both on and reads
`4.RST/3.Production`. Cron is system configuration only.

| Property | Default | Purpose |
| --- | --- | --- |
| `timesheet.sharepoint.site` | `…/sites/CMA-SharedKPIAutomation` | Timesheet document-library site |
| `timesheet.sharepoint.library` | `Timesheet` | Document library display name |
| `timesheet.sharepoint.root` | dev, uat, pre, prod `4.RST/3.Production` | RST folder (`Daily`, `Monthly`, `Manual/{Timesheet,Volume,Calendar,Support,CycleTime}`, `Template`) |
| `country.sharepoint.list` | `REF Customer Country` | Active customer country names (`Title`, `Status=Active`) |
| `country.mapping.folder` | `4.RST/3.Production/Country Mapping` | Carrier and Customer Country workbook shared by every runtime profile |
| `timesheet.sync.daily.enabled` | `false` | Register Daily Quartz job |
| `timesheet.sync.daily.cron` | `0 0 6 * * ?` | Daily Quartz cron |
| `timesheet.sync.monthly.enabled` | `false` | Register Monthly Quartz job |
| `timesheet.sync.monthly.cron` | `0 30 6 * * ?` | Monthly Quartz cron |
| `process.remote` | `true` in dev / pre / prod (`PROCESS_REMOTE`) | GBS Process from SharePoint list via Graph when true |
| `process.classpath-location` | `timesheet/GBS Process.csv` | Local catalog; ignored when `remote=true` |
| `process.sharepoint.site` | `…/sites/CMA-GlobalBusinessServices` | Site that hosts the GBS Process list |
| `process.sharepoint.list` | `GBS Process` | SharePoint list display name |

Remote Process catalog uses the same Graph app as Timesheet (`MS_GRAPH_*`).
That app already reaches `CMA-SharedKPIAutomation`; for `process.remote=true` it
also needs site access on `CMA-GlobalBusinessServices` (`Sites.Selected` grant
or `Sites.Read.All`). Live check:
`MicrosoftGraphProcessListIT`.

On a scheduled run, the same `driveItemId` + `etag` on the same business date,
or the same content hash, skips cutover. An older filename date than the ACTIVE
snapshot is skipped for that scheduled run. An admin SharePoint start replaces
the ACTIVE snapshot with the newest file in the folder. A single bad row does
not fail the file. Old ACTIVE headers are archived, not deleted.

## Verification

```sh
./mvnw verify
```

Unit and H2-backed API tests always run.
