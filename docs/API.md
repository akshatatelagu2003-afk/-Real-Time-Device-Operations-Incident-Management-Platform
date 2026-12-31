# API Documentation — Device Operations Platform

Base URL: `http://localhost:8080`
WebSocket URL: `ws://localhost:8080/ws/live?token=<jwt>`

---

## Authentication

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| `POST` | `/api/auth/login` | Public | Authenticate operator/admin and receive HS256 JWT |
| `POST` | `/api/auth/register` | Public | Register a new `OPERATOR` user account |
| `GET`  | `/api/auth/me` | Bearer JWT | Return current authenticated user profile |

**Login Example:**
```json
POST /api/auth/login
{
  "username": "admin",
  "password": "admin123"
}
```
Response `200 OK`:
```json
{
  "token": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...",
  "tokenType": "Bearer",
  "expiresAt": "2027-01-01T04:00:00Z",
  "user": {
    "id": 1,
    "username": "admin",
    "email": "admin@deviceops.io",
    "fullName": "Alex Morgan",
    "role": "ADMIN",
    "active": true
  }
}
```

---

## Health Check

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| `GET`  | `/api/health` | Public | Returns service & MySQL status, uptime, device count, active WS clients |

Returns `200 OK` when healthy (`status: "UP"`) or `503 Service Unavailable` if MySQL is unreachable.

---

## Devices

All endpoints require `Authorization: Bearer <token>`.

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/devices` | List all registered devices ordered by `deviceId` |
| `GET` | `/api/devices/{deviceId}` | Get single device details |
| `GET` | `/api/devices/{deviceId}/events?limit=25` | Recent events for a specific device |
| `POST` | `/api/devices` | Register a new device |
| `PUT` | `/api/devices/{deviceId}` | Update device metadata/status |
| `DELETE` | `/api/devices/{deviceId}` | Delete device and associated events/incidents |

---

## Event Ingestion

`POST /api/events` and `POST /api/events/batch` accept **either** `X-Device-API-Key: <key>` **or** `Authorization: Bearer <token>`.

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/events` | Ingest a single device event |
| `POST` | `/api/events/batch` | Ingest a batch of events (e.g., replay after reconnect) |
| `GET` | `/api/events?deviceId=&eventType=&limit=50` | Retrieve recent persisted events (Bearer JWT) |

**Ingest Request:**
```json
POST /api/events
Headers: X-Device-API-Key: devops-device-key-2026
{
  "eventId": "DEV-101-TEM-8A12F3C4",
  "deviceId": "DEV-101",
  "eventType": "TEMPERATURE",
  "eventTimestamp": "2026-12-31T16:40:00Z",
  "payload": {
    "temperature": 88.5,
    "unit": "C"
  }
}
```
Responses:
- `201 Created`: `{ "status": "ACCEPTED", "duplicate": false, "delayed": false, "outOfOrder": false, "incidentsTriggered": 1, ... }`
- `200 OK`: `{ "status": "DUPLICATE", "duplicate": true, ... }` (safe idempotent suppression)
- `400 Bad Request`: invalid schema, missing temperature, out-of-range reading, or excessive future clock skew
- `404 Not Found`: `deviceId` is not registered

---

## Incidents

All endpoints require `Authorization: Bearer <token>`.

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/incidents?status=&severity=&deviceId=&limit=100` | List/filter incidents |
| `GET` | `/api/incidents/{id}` | Get incident detail |
| `POST` | `/api/incidents/{id}/acknowledge` | Transition `OPEN` → `ACKNOWLEDGED` (body: `{ "notes": "..." }`) |
| `POST` | `/api/incidents/{id}/resolve` | Transition `OPEN`/`ACKNOWLEDGED` → `RESOLVED` (clears dedup key) |

Invalid transitions (e.g., acknowledging a `RESOLVED` incident) return `409 Conflict`.

---

## Rules Management

All endpoints require `Authorization: Bearer <token>`.

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/rules` | List all alerting rules |
| `GET` | `/api/rules/{id}` | Get rule detail |
| `POST` | `/api/rules` | Create a new rule |
| `PUT` | `/api/rules/{id}` | Update rule configuration |
| `PATCH` | `/api/rules/{id}/toggle` | Enable/disable rule (`{ "enabled": true }`) |
| `DELETE` | `/api/rules/{id}` | Delete a rule |

Rule types: `TEMPERATURE_THRESHOLD`, `OFFLINE_DURATION`, `ERROR_EVENT`.

---

## Dashboard Statistics

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| `GET` | `/api/dashboard/stats` | Bearer JWT | Returns live device counts, incident counts by severity, event flags, recent events/incidents, and full device list |

---

## WebSocket Events (`/ws/live?token=<jwt>`)

Server broadcasts JSON envelopes:
```json
{
  "type": "EVENT_INGESTED | DEVICE_UPDATED | DEVICE_DELETED | INCIDENT_CREATED | INCIDENT_UPDATED | RULE_UPDATED | RULE_DELETED",
  "timestamp": "2026-12-31T16:40:00.123Z",
  "data": { ... }
}
```
Heartbeat: clients may send plain text `"PING"` and receive `{"type":"PONG"}`.

---

## Java Device Simulator Control API (`http://localhost:8090`)

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/status` | Current status & counters for all 6 simulated devices |
| `POST` | `/start-all` | Start all devices |
| `POST` | `/stop-all` | Stop all devices |
| `POST` | `/anomalies/toggle` | Toggle automatic random anomaly generation |
| `POST` | `/devices/{id}/start` | Start one simulated device |
| `POST` | `/devices/{id}/stop` | Stop one simulated device |
| `POST` | `/devices/{id}/disconnect` | Disconnect device & start buffering events locally |
| `POST` | `/devices/{id}/reconnect` | Reconnect device & replay all buffered events |
| `POST` | `/devices/{id}/spike` | Emit abnormal temperature spike (>88°C) |
| `POST` | `/devices/{id}/error` | Emit `ERROR` event |
| `POST` | `/devices/{id}/duplicate` | Resend previous `eventId` to test duplicate prevention |
