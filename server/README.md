# MainAiosnova backend

Spring Boot 4.1.1 / Java 21 backend, following PosSystem's `server/` layout.
This service provides deployment health checks and opt-in MySQL connectivity.
It has no authentication or business APIs, and the frontend continues using browser mocks.

## Local development

From `server/` in PowerShell, with JDK 21 installed:

```powershell
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
```

In another terminal:

```powershell
curl.exe http://127.0.0.1:8082/api/health
curl.exe http://127.0.0.1:8082/actuator/health
```

The packaged application is `target/mainaios-server.jar`. Configure
`SERVER_ADDRESS`, `SERVER_PORT` and `APP_COMMIT` through environment variables.
The defaults bind only to `127.0.0.1:8082`. Check that this port is available
before starting; keep the selected port consistent with the deployment files.

## EC2 setup

Deployment uses the existing MainAiosnova repository SSH secrets and
`maindeploy` account. Runtime user `mainbackend`, service `mainaios-backend`,
directory `/opt/mainaios-backend`, and `/etc/mainaios/backend.env` are independent
of PosSystem. The setup script targets Amazon Linux 2023 and refuses to proceed
if port 8082 belongs to another service. It preserves an existing backend.env.
No inbound EC2 rule for port 8082 is needed; Nginx connects through localhost.

1. From the project root on Windows, upload `deploy/` using your EC2 admin key
   (replace both placeholders with your actual values):

   ```powershell
   scp -i "C:\path\EC2-admin.pem" -r .\deploy ec2-user@EC2_PUBLIC_IP:/home/ec2-user/mainaios-deploy
   ```

2. In the EC2 terminal:

   ```bash
   sudo bash /home/ec2-user/mainaios-deploy/setup-backend.sh
   ```

   This installs Java 21, creates the runtime user and release directories,
   installs/enables the systemd service, and permits `maindeploy` to restart only
   `mainaios-backend.service`. It starts after the first JAR deployment.

3. In GitHub Settings → Secrets and variables → Actions → Variables, create
   repository variable `BACKEND_DEPLOY_ENABLED` with value `true` (not a secret).
   Before that variable is set, the workflow builds/tests but skips deployment.
   Existing `EC2_HOST`, `EC2_USER=maindeploy`, `EC2_SSH_KEY`, and
   `EC2_KNOWN_HOSTS` secrets are reused without modification.

4. Commit/push `server/`, `deploy/`, `.gitattributes`, and
   `.github/workflows/deploy-backend.yml` to `main`. The backend workflow runs
   tests, packages/uploads the JAR, switches releases, restarts systemd, and
   verifies the deployed commit and health. For manual retry, run the entire
   workflow to generate a fresh release ID. PRs build and test only.

5. On EC2, verify the first deployment:

   ```bash
   sudo systemctl status mainaios-backend --no-pager
   curl -f http://127.0.0.1:8082/api/health
   sudo journalctl -u mainaios-backend -n 100 --no-pager
   ```

## MySQL connection

The default profile starts without a database. To enable the dedicated `mainaios`
database in the existing `aiosnova-mysql` container, edit
`/etc/mainaios/backend.env` on EC2 (keep SERVER_ADDRESS and SERVER_PORT):

```properties
SPRING_PROFILES_ACTIVE=database
DB_URL=jdbc:mysql://127.0.0.1:3306/mainaios
DB_USERNAME=mainaios_app
DB_PASSWORD="your_actual_password"
```

This is a systemd EnvironmentFile: quote passwords containing spaces or `#`, and
escape any literal double quotes or backslashes inside double quotes. Do not put
this file or actual passwords in Git. The root-owned file should remain mode 600.
The Spring process runs on the host, so it uses the container's published local
port 3306; the separate RentalApp container uses port 3307.

Deploy the JDBC-enabled backend before enabling this profile. Then restart and
check the local Actuator endpoint, which now includes MySQL connectivity:

```bash
sudo systemctl restart mainaios-backend
curl -f http://127.0.0.1:8082/actuator/health
sudo journalctl -u mainaios-backend -n 80 --no-pager
```

`/api/health` reports service identity/commit only; use `/actuator/health` to
verify the database. Health details stay hidden, while DB failure returns a
non-success health response. This setup does not create business tables or run
schema migrations. Existing schemas and accounts for other apps are unaffected.

## Nginx API routing

After the backend is healthy, back up `/etc/nginx/conf.d/main.conf` and insert
`deploy/nginx-api.conf.example` inside its existing HTTPS server block.
Preserve the existing Certbot TLS settings and frontend locations.

```bash
sudo nginx -t && sudo systemctl reload nginx
curl -f --resolve main.aiosnova.com:443:127.0.0.1 https://main.aiosnova.com/api/health
```

Only `/api/` is proxied. Actuator endpoints remain local. Frontend MSW can still
intercept API requests in the browser; implementing business APIs and migrating
those handlers is a separate step. Verify backend health with curl independently.

## Releases and rollback

The deployment checks the JAR checksum, uses a separate release directory and
atomic `current` symlink switch, and restores/restarts the previous release if
health verification fails. A first deployment has no previous JAR to restore;
inspect the journal and deploy a corrected release. Restarting a single process
causes a brief API interruption. Old releases/uploads are retained for manual
cleanup. Frontend and backend deployments are independent, and no database
migrations are run by this initial service.
