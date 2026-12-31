# Device Operations Platform

A complete full-stack **Real-Time Device Operations & Incident Management Platform** for monitoring industrial IoT devices across multiple locations, evaluating configurable alerting rules, preventing duplicate events and incidents, pushing live updates over WebSocket, and managing incident acknowledgements and resolutions.

---

## Tech Stack

- **Frontend:** React 18, JavaScript (Vite), React Router, Axios, Lucide Icons, HTML5, CSS3
- **Backend:** Java 21 (works on JDK 21–25), Spring Boot 3.5.3, Spring Web, Spring Data JPA, Spring WebSocket, Bean Validation, BCrypt, HS256 JWT
- **Database:** MySQL 8.0 (with H2 MySQL-compatibility mode for automated tests and optional offline dev)
- **Device Simulator:** Standalone lightweight zero-dependency Java application (`java.net.http.HttpClient` + built-in HTTP control server + interactive CLI)
- **Build Tool:** Maven

---

## Features Implemented

- **Authentication:** Operator login, registration, BCrypt password hashing, HS256 JWT sessions, separate `X-Device-API-Key` machine ingestion authentication.
- **Dashboard:** Live database-backed KPI cards (Total Devices, Online, Offline, Active Incidents, Events Processed), device status overview bars, active incidents by severity, recent incidents with quick acknowledge, recent events feed, and live fleet cards — updated via WebSocket.
- **Device Management:** Register, edit, delete, search, filter, and inspect devices with recent per-device telemetry history.
- **Incident Management:** Auto-generated incidents from rules, deduplicated per `(deviceId, ruleId)` using a DB-level `UNIQUE (active_dedup_key)` constraint, filter by status (`OPEN`, `ACKNOWLEDGED`, `RESOLVED`) & severity, detail modal with occurrence count, timeline, and resolution notes.
- **Live Events Stream:** Real-time WebSocket stream with Pause/Resume, Device/Type/Flag filters, and visual `DELAYED` / `OUT-OF-ORDER` indicators.
- **Rules Management:** Create, edit, delete, and enable/disable rules for `TEMPERATURE_THRESHOLD`, `OFFLINE_DURATION`, and `ERROR_EVENT`.
- **Java Device Simulator:** Simulates 6 devices (`DEV-101`–`DEV-106`) with automatic temperature/status events, disconnect + local buffering + replay on reconnect, manual temperature spikes, `ERROR` events, and duplicate event testing — controllable via **CLI** or the **Device Simulator UI page**.
- **Reliability:** Payload validation, clock-skew guard, duplicate suppression via `UNIQUE(event_id)`, delayed & out-of-order handling (preserving newer device snapshots), scheduled offline detection (`DeviceHealthMonitor`), transactional after-commit WebSocket broadcasting, and `GET /api/health`.

---

## Prerequisites

- **Java JDK 21+** (tested on JDK 25 LTS)
- **Maven 3.8+**
- **Node.js 18+** & npm
- **MySQL 8.0** running locally on port `3306`

---

## Quick Start (Run Locally)

### 1. Prepare MySQL Database
By default, the backend connects to `jdbc:mysql://localhost:3306/device_ops_db` with `createDatabaseIfNotExist=true`, username `root`, password `root` (override via `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` environment variables).

To initialize the schema explicitly using MySQL:
```sql
mysql -u root -p < docs/schema.sql
```

### 2. Start the Spring Boot Backend (`:8080`)
```powershell
cd backend
# Override DB credentials if different from root/root:
$env:DB_USERNAME="root"
$env:DB_PASSWORD="your_mysql_password"

mvn spring-boot:run
```
> **No local MySQL available right now?** Start with the built-in H2 MySQL-compatibility profile instead:
> ```powershell
> mvn spring-boot:run -Dspring-boot.run.profiles=dev-h2
> ```

On startup, `DataInitializer` automatically seeds:
- **Admin account:** `admin` / `admin123`
- **Operator account:** `operator` / `operator123`
- **6 industrial devices:** `DEV-101` through `DEV-106`
- **4 default alert rules:** High Temp (`> 80°C`), Critical Overheat (`> 95°C`), Device Offline (`>= 5 min`), Device Error Event

Verify health:
```powershell
curl http://localhost:8080/api/health
```

### 3. Start the Java Device Simulator (`:8090`)
Open a second terminal:
```powershell
cd simulator
mvn package
java -jar target/device-simulator-1.0.0.jar
```
The simulator automatically starts streaming events for all 6 devices to `http://localhost:8080/api/events` and exposes its control API on `http://localhost:8090`. You can also control devices right in the terminal:
```
list
disconnect DEV-101
reconnect DEV-101
spike DEV-103 92.5
error DEV-102
stop all
start all
```

### 4. Start the React Frontend (`:5173`)
Open a third terminal:
```powershell
cd frontend
npm install
npm run dev
```
> **Windows tip:** If your project folder path contains `&` (like `Operations & Incident`), `cmd.exe` splits `npm run dev` on `&`. Launch Vite directly with Node instead:
> ```powershell
> node node_modules/vite/bin/vite.js
> ```
Open **http://localhost:5173** and sign in with `admin` / `admin123` (or click **Fill Admin**).

---

## Running Automated Tests

The backend integration suite validates all 9 reliability scenarios (normal ingestion, duplicate suppression, invalid payloads, offline detection & incident, buffered replay & out-of-order handling, high-temp incidents, duplicate incident suppression, acknowledge/resolve lifecycle, and health check):

```powershell
cd backend
mvn test
```

---

## Documentation Deliverables

- [docs/schema.sql](docs/schema.sql) — Complete MySQL 8.0 DDL schema with constraints and indexes
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — Mermaid architecture & sequence diagrams, design decisions, folder structure, and key classes
- [docs/API.md](docs/API.md) — Full REST, WebSocket, and Simulator Control API reference
- [docs/TEST_CASES.md](docs/TEST_CASES.md) — Automated integration test matrix and manual E2E checklist
- [docs/DEPLOYMENT_AND_SCALING.md](docs/DEPLOYMENT_AND_SCALING.md) — Production hardening and horizontal scaling guide
