# Architecture — Device Operations Platform

## 1. High-Level System Architecture

```mermaid
flowchart LR
    subgraph Edge["Industrial Edge / Simulator"]
        SIM["Java Device Simulator<br/>(6 Virtual Devices)<br/>Local Buffer & Replay"]
        SIMAPI["Simulator Control API<br/>(HTTP :8090)"]
    end

    subgraph Backend["Spring Boot Backend (:8080)"]
        AUTH["AuthInterceptor & JwtService<br/>(HS256 JWT + Device API Key)"]
        CTRL["REST Controllers<br/>(Auth, Devices, Events,<br/>Incidents, Rules, Dashboard, Health)"]
        INGEST["EventIngestionService<br/>(Validation, Dedup,<br/>Delayed & Out-of-Order)"]
        RULES["RuleEngineService<br/>(Active Rule Evaluation &<br/>Incident Deduplication)"]
        MON["DeviceHealthMonitor<br/>(@Scheduled Offline Tracker)"]
        WS["OperationsWebSocketHandler<br/>(/ws/live)"]
        PUB["LiveUpdatePublisher<br/>(After-Commit Broadcast)"]
    end

    subgraph DB["Persistence Layer"]
        MYSQL[("MySQL 8.0<br/>device_ops_db")]
    end

    subgraph UI["Frontend (React + Vite :5173)"]
        WEB["Operator Dashboard<br/>(Dashboard, Devices, Incidents,<br/>Live Events, Rules, Simulator)"]
    end

    SIM -- "POST /api/events<br/>(X-Device-API-Key)" --> AUTH
    AUTH --> CTRL
    CTRL --> INGEST
    INGEST --> MYSQL
    INGEST --> RULES
    RULES --> MYSQL
    MON --> MYSQL
    MON --> RULES
    INGEST --> PUB
    RULES --> PUB
    MON --> PUB
    PUB --> WS
    WS -- "Live JSON Push<br/>(EVENT_INGESTED, DEVICE_UPDATED,<br/>INCIDENT_CREATED/UPDATED)" --> WEB
    WEB -- "REST API (Axios + Bearer JWT)" --> AUTH
    WEB -- "Simulator Controls" --> SIMAPI
```

## 2. End-to-End Event Ingestion & Incident Flow

```mermaid
sequenceDiagram
    participant Sim as Java Device Simulator
    participant API as EventController
    participant Ing as EventIngestionService
    participant DB as MySQL 8.0
    participant Rule as RuleEngineService
    participant WS as WebSocket (/ws/live)
    participant UI as React Dashboard

    Sim->>API: POST /api/events (eventId, deviceId, type, timestamp, payload)
    API->>Ing: ingestEvent(request)
    Ing->>Ing: Validate timestamp skew & payload schema
    Ing->>DB: Check UNIQUE event_id
    alt Duplicate eventId
        DB-->>Ing: Exists
        Ing-->>Sim: 200 OK {status: "DUPLICATE"}
    else New eventId
        Ing->>DB: Load Device
        Ing->>Ing: Flag delayed (>30s) & outOfOrder (< lastEventTimestamp)
        Ing->>DB: INSERT device_events
        opt Not Out-of-Order
            Ing->>DB: UPDATE devices (status, temp, lastSeen)
        end
        Ing->>Rule: evaluateEvent(device, event, payload)
        Rule->>DB: Query enabled rules & check active_dedup_key
        alt Active incident exists
            Rule->>DB: UPDATE incidents (occurrence_count + 1)
            Rule->>WS: Broadcast INCIDENT_UPDATED (after commit)
        else No active incident
            Rule->>DB: INSERT incidents (status=OPEN, active_dedup_key)
            Rule->>WS: Broadcast INCIDENT_CREATED (after commit)
        end
        Ing->>WS: Broadcast EVENT_INGESTED & DEVICE_UPDATED (after commit)
        Ing-->>Sim: 201 Created {status: "ACCEPTED"}
        WS-->>UI: Push live updates (no refresh needed)
    end
```

## 3. Core Architecture Decisions

### Idempotent Ingestion (Duplicate Prevention)
Every event carries a client-generated unique `event_id`. The `device_events` table enforces `UNIQUE (event_id)`. On retries or replays, the backend checks existence first and catches `DataIntegrityViolationException` for concurrent races, returning an idempotent `200 OK` with `"duplicate": true`.

### Delayed & Out-of-Order Telemetry Handling
Each event records both:
- `event_timestamp` — when the device actually measured the reading
- `received_at` — when the backend ingested it

If `received_at - event_timestamp > 30s`, the event is flagged `delayed = true`.
If `event_timestamp < device.last_event_timestamp`, the event is flagged `out_of_order = true`.
Out-of-order events are **still persisted** for audit completeness and **still evaluated** for anomalies (like buffered `ERROR` events), **without overwriting** the device's newer live temperature or status snapshot.

### Duplicate Incident Prevention
Active incidents compute `active_dedup_key = "<deviceId>:<ruleId>"`.
- `incidents.active_dedup_key` has a `UNIQUE` index in MySQL.
- Repeated abnormal readings (e.g., `85°C`, `88°C`, `91°C`) find the existing `OPEN` or `ACKNOWLEDGED` incident, increment `occurrence_count`, refresh `last_triggered_at` / `last_trigger_value`, and broadcast `INCIDENT_UPDATED`.
- When an operator resolves an incident, `active_dedup_key` is cleared to `NULL`. MySQL permits unlimited `NULL` values in a `UNIQUE` column, so historical resolved incidents remain intact while a new violation cleanly opens a fresh incident.

### Transactional After-Commit WebSocket Broadcast
`LiveUpdatePublisher` hooks into Spring's `TransactionSynchronizationManager.registerSynchronization(...afterCommit...)` so React clients never receive notifications for rolled-back database writes.

### Authentication & Authorization Separation
- **Operators** authenticate via `POST /api/auth/login` (BCrypt password verification) and receive an HS256 JWT token used for all operator REST APIs and the `/ws/live?token=<jwt>` WebSocket handshake.
- **Devices / Simulator** authenticate against `POST /api/events` and `POST /api/events/batch` using the `X-Device-API-Key` header, keeping machine credentials separate from human accounts.

## 4. Failure Guarantees & Remaining Limitations

| Failure Scenario | Chosen Guarantee | Remaining Limitation |
|---|---|---|
| **Duplicate event delivery** | Idempotent ingestion enforced by `UNIQUE(event_id)` in MySQL; duplicates return `200 OK` (`DUPLICATE`) without re-running rules. | Assumes devices generate stable `eventId` UUIDs across retries. |
| **Event accepted but processing fails** | Ingestion + rule evaluation run in a single DB transaction (atomic rollback on DB errors), while external notifications are isolated in `NotificationService` so notification failures never roll back incidents. | No separate async Dead-Letter Queue (DLQ) for partial post-accept processing; a DB failure returns `500` so the device/simulator retries. |
| **Worker / process restarts** | All devices, events, rules, incidents, rule-evaluation logs, and notification deliveries are persisted in MySQL 8.0. | Simulator's offline buffer (`ConcurrentLinkedQueue`) is in-memory; if the simulator process itself restarts while disconnected, buffered events are lost. |
| **External notification service unavailable** | Failed deliveries are persisted with `status = FAILED` and `error_message`, surfaced in the UI, and can be retried individually or in bulk (`POST /api/notifications/retry-failed`). | Retries are manual/API-triggered in this prototype rather than scheduled with exponential backoff. |
| **Device reconnects after offline period** | Simulator buffers locally and replays on reconnect; backend marks `delayed` / `outOfOrder`, preserves newer device snapshots, and restores `ONLINE`. | Very large offline backlogs are replayed sequentially over HTTP rather than compressed batches. |
| **Ingestion exceeds processing capacity** | `EventIngestionService` bounds concurrent ingestions via a configurable `Semaphore` (`app.events.max-concurrent-ingestions`) and sheds excess load with `429 Too Many Requests` + `Retry-After: 2`. | Single-node in-memory semaphore; multi-instance deployments should front ingestion with Kafka/RabbitMQ (see `docs/DEPLOYMENT_AND_SCALING.md`). |

## 5. Folder Structure & Important Classes

```
Real-Time Device Operations & Incident Management Platform/
├── backend/                          # Spring Boot 3.5.3 + Java 21 + Maven
│   └── src/main/java/com/deviceops/
│       ├── DeviceOpsApplication.java         # Entry point (@EnableScheduling)
│       ├── config/
│       │   ├── DataInitializer.java          # Seeds demo users, 6 devices, 4 rules
│       │   ├── GlobalExceptionHandler.java   # Uniform JSON error responses
│       │   ├── WebConfig.java                # CORS + AuthInterceptor registration
│       │   └── WebSocketConfig.java          # Registers /ws/live endpoint
│       ├── security/
│       │   ├── JwtService.java               # Zero-dependency HS256 JWT signer/verifier
│       │   └── AuthInterceptor.java          # Bearer JWT + X-Device-API-Key gate
│       ├── websocket/
│       │   └── OperationsWebSocketHandler.java # Manages WS sessions & broadcasts
│       ├── model/entity/                     # JPA entities (User, Device, DeviceEvent, Rule, Incident)
│       ├── model/enums/                      # Statuses, EventType, RuleType, Severity, UserRole
│       ├── repository/                       # Spring Data JPA repositories
│       ├── dto/                              # Java record DTOs with Bean Validation
│       ├── service/
│       │   ├── AuthService.java              # BCrypt login/register
│       │   ├── DeviceService.java            # Device CRUD
│       │   ├── EventIngestionService.java    # Validation, dedup, delayed/out-of-order
│       │   ├── RuleEngineService.java        # Evaluates rules + incident dedup
│       │   ├── IncidentService.java          # Acknowledge/resolve lifecycle
│       │   ├── RuleService.java              # Rule CRUD & enable/disable toggle
│       │   ├── DashboardService.java         # Live aggregated KPI statistics
│       │   ├── DeviceHealthMonitor.java      # Scheduled offline detector
│       │   └── LiveUpdatePublisher.java      # After-commit WS event publisher
│       └── controller/                       # REST controllers
├── simulator/                        # Standalone lightweight Java Simulator (zero external deps)
│   └── src/main/java/com/deviceops/simulator/
│       ├── SimulatorApplication.java         # Control HTTP server (:8090) + CLI menu
│       ├── SimulatorManager.java             # Manages 6 devices & tick scheduler
│       ├── SimulatedDevice.java              # Telemetry, offline buffer, replay, faults
│       ├── EventSender.java                  # Java HttpClient -> backend /api/events
│       └── SimulatedEvent.java               # Event record & JSON serializer
├── frontend/                         # React 18 + Vite + React Router + Axios
│   └── src/
│       ├── api/client.js                     # Axios instance + JWT interceptor + API helpers
│       ├── context/AuthContext.jsx           # Auth session & token storage
│       ├── context/LiveDataContext.jsx       # Shared WebSocket client + toast alerts
│       ├── components/Layout.jsx             # Sidebar + topbar + live indicator
│       └── pages/                            # Login, Dashboard, Devices, Incidents, LiveEvents, Rules, Simulator
└── docs/                             # Schema, Architecture, API, Tests, Scaling docs
```
