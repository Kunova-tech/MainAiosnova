# MainAiosnova

Complete React + TypeScript + Vite frontend copied from aiosnova, including all source pages, routes, sidebar, company/module tabs, UI components, translations, themes and public assets.

A Spring Boot backend skeleton now lives in `server/`, with independent EC2 deployment scripts in `deploy/`. See [server/README.md](server/README.md) for setup. It currently provides health checks only, with no database or business APIs. Vite has no API proxy. Demo API responses continue to run in the browser through MSW, including in the production preview.

## Run

```powershell
npm.cmd install
npm.cmd run dev
```

Open http://localhost:5175. The workspace opens directly to POS Categories with the standalone POS sidebar from `feature/pos-sidebar`, a sample session and Acme Retail selected. The sidebar starts expanded on reload. Main Sidebar opens System → Core (Employees, Organization, Roles & Access, Activity); all other main navigation sections are hidden. Categories and Items include the branch's local mock data. To preview login, open `/login`, use `demo@aios.dev`, click **Send OTP**, then enter `123456` and sign in. No email is sent.

```powershell
npm.cmd run build
npm.cmd run preview
```

## Deployment

The frontend is published at `https://main.aiosnova.com` using
`.github/workflows/deploy.yml`. Pushes to `main` and manual workflow runs build
the frontend and upload a release to EC2 over SSH, matching PosSystem's release
and rollback process.

Configure these GitHub Actions repository secrets under Settings → Secrets and
variables → Actions:

- `EC2_HOST`: EC2 public IP or SSH hostname.
- `EC2_USER`: `maindeploy`.
- `EC2_SSH_KEY`: complete unencrypted private key dedicated to MainAiosnova and authorized for `maindeploy`.
- `EC2_KNOWN_HOSTS`: trusted SSH host key entries matching `EC2_HOST`.

Repository SSH authentication and the EC2 deployment key are separate. Use a
dedicated deployment key for `maindeploy`, independent of PosSystem's key.
The trusted known-hosts entry may be shared when both projects use the same EC2
SSH endpoint. Secret values cannot be read back from GitHub. Never commit private keys.

The EC2 setup must provide `/var/www/mainaios/releases`, an existing
`/var/www/mainaios/current` symlink pointing to a release with `index.html`, and
`/home/maindeploy/uploads`, all writable by `maindeploy`. Nginx must serve
`/var/www/mainaios/current` for `main.aiosnova.com` with a valid HTTPS certificate
and SPA fallback to `index.html`. The workflow verifies the new commit through
local HTTPS and restores the previous symlink if verification fails. Its
`/version.txt` response must use `Cache-Control: no-cache`.

This deploys the frontend demo with browser mocks; it does not deploy an API or
connect a production database. After a successful run, check `/version.txt`
against the deployed Git commit and open `/login` in a browser.

## Demo data

The original company, employee, organization, Agent and Knowledge fixtures are retained. A sample Provider and Model are added. Demo session setup lives in `src/mocks/previewSession.ts`; browser API fixtures are registered in `src/mocks/browser.ts` and `src/mocks/handlers/previewHandlers.ts`.

This is a frontend preview: model calls, email delivery, real authentication and backend-only actions are not connected. Unsupported API operations return an explicit demo error instead of contacting the original backend. Demo edits are browser memory only and reset on reload. Pages that were placeholders in the source remain placeholders.
