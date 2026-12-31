# Test Cases — Device Operations Platform

Automated integration tests live in `backend/src/test/java/com/deviceops/DeviceOpsIntegrationTests.java` and run with `mvn test` using an in-memory H2 database configured in MySQL compatibility mode (`MODE=MySQL`).

| # | Scenario | Method / Action | Expected Result | Automated Test |
|---|----------|----------------|-----------------|----------------|
| 1 | Normal event ingestion | `POST /api/events` with valid `TEMPERATURE` payload (`54.5°C`) | `201 Created`, `status=ACCEPTED`, `device.status=ONLINE`, `device.currentTemperature=54.5`, dashboard counts reflect live data | `normalEventIngestion()` |
| 2 | Duplicate event received twice | Send identical `eventId` twice to `POST /api/events` | 1st: `201 Created` (`duplicate=false`); 2nd: `200 OK` (`status=DUPLICATE`, `duplicate=true`); only 1 row stored in DB | `duplicateEventPrevention()` |
| 3 | Invalid event payload | Send missing temperature, `9999°C`, unknown `deviceId`, or timestamp +1h in future | Rejected with `400 Bad Request` / `404 Not Found` and structured JSON error message | `invalidEventPayloadRejected()` |
| 4 | Device goes offline | Set `lastSeen` > 6 min ago and run `DeviceHealthMonitor.checkDeviceHealth()` | Device transitions to `OFFLINE`; `OFFLINE_DURATION` rule creates `DEVICE_OFFLINE` incident | `deviceOfflineDetectionAndIncident()` |
| 5 | Device reconnects & replays buffered events | Send current event (`60°C`), then replay older buffered event (`48°C`, -120s) | Buffered event accepted with `delayed=true`, `outOfOrder=true`; live device snapshot stays `60°C` | `replayBufferedDelayedAndOutOfOrderEvents()` |
| 6 | Abnormal temperature triggers incident | Send `TEMPERATURE` event `> 80°C` | `HIGH_TEMPERATURE` incident created with `status=OPEN`, severity `HIGH`, broadcast via WebSocket | `abnormalTempAndIncidentDeduplication()` |
| 7 | Repeated abnormal readings deduplicate | Send 3 consecutive spikes (`85°C`, `86°C`, `87°C`) | Exactly **1** active incident exists with `occurrenceCount=3` (no duplicate incident flood) | `abnormalTempAndIncidentDeduplication()` |
| 8 | Incident acknowledge & resolve workflow | Acknowledge → double-acknowledge → resolve → emit new error | Status moves `OPEN → ACKNOWLEDGED → RESOLVED`; double-ack returns `409 Conflict`; new error after resolution opens a fresh incident (`count=2`) | `incidentAcknowledgeAndResolveWorkflow()` |
| 9 | Backend health check | `GET /api/health` | `200 OK`, `status="UP"`, `database="UP"`, accurate device count | `backendHealthCheck()` |
| 10 | Unauthenticated API guard | `GET /api/devices` without Bearer token | `401 Unauthorized` | `unauthorizedAccessRejected()` |

## Manual End-to-End Verification Checklist (UI + Simulator)

1. Open `http://localhost:5173` → Login page renders → click **Fill Admin** → **Sign In to Console** → redirects to Dashboard.
2. Start the Java Device Simulator → verify devices flip from `OFFLINE` to `ONLINE` in real time on Dashboard & Devices page without refreshing.
3. Open **Live Events** page → confirm new rows stream in live via WebSocket.
4. Open **Device Simulator** page → click **Disconnect** on `DEV-101` → wait 10s → verify `Buffered` counter increments → click **Reconnect** → verify replayed events show `DELAYED` / `OUT-OF-ORDER` badges where applicable.
5. Click **Temp Spike** on `DEV-103` twice → verify toast alert appears instantly and **Incidents** page shows 1 `HIGH_TEMPERATURE` incident with `×2 events`.
6. Click **Dup Test** on any device → verify Live Events table does NOT add a duplicate row.
7. Open the incident → click **Acknowledge** → add resolution notes → click **Mark Resolved** → verify sidebar badge decrements immediately.
8. Open **Rules Management** → disable `Device Error Event` → click **Error** in Simulator → confirm event arrives in Live Events without creating a new incident.
