# Deployment & Scaling Notes

## 1. Environment Variables (Production Configuration)

| Variable | Default | Purpose |
|----------|---------|---------|
| `SERVER_PORT` | `8080` | Spring Boot HTTP & WebSocket port |
| `DB_URL` | `jdbc:mysql://localhost:3306/device_ops_db?...` | MySQL 8.0 JDBC URL |
| `DB_USERNAME` | `root` | MySQL username |
| `DB_PASSWORD` | `root` | MySQL password (use secret manager in prod) |
| `JWT_SECRET` | *(dev key)* | Strong 256-bit random HS256 secret (mandatory override in prod) |
| `SIMULATOR_API_KEY` | `devops-device-key-2026` | Machine ingestion key (use per-device certs/keys in prod) |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Comma-separated frontend origins |
| `VITE_API_URL` | `http://localhost:8080` | Frontend backend API base URL |
| `VITE_SIMULATOR_URL` | `http://localhost:8090` | Frontend simulator control URL |

## 2. Production Hardening Checklist

- Replace `spring.jpa.hibernate.ddl-auto=update` with versioned **Flyway** or **Liquibase** migrations seeded from `docs/schema.sql`.
- Set `app.seed.demo-data=false` and create admin credentials securely during provisioning.
- Terminate TLS (HTTPS + WSS) at a reverse proxy (Nginx / ALB / Traefik).
- Replace the shared `X-Device-API-Key` with **mutual TLS (mTLS)** or per-device rotated API tokens.
- Use `npm run build` in `frontend/` and serve the static `dist/` bundle via Nginx or a CDN with SPA fallback (`try_files $uri /index.html`).

## 3. Scaling Strategy (100s → 100,000+ Devices)

1. **Decouple Ingestion with a Message Broker (Kafka / MQTT / RabbitMQ)**
   - Edge devices publish telemetry via MQTT (EMQX / HiveMQ) or HTTP to an ingestion gateway that writes to **Apache Kafka**, partitioned by `device_id` (preserving per-device ordering).
   - Stateless Spring Boot consumer workers process events, run the rule engine, and persist batches to MySQL / TimescaleDB.
2. **Time-Series Storage & Archiving**
   - Keep operational tables (`users`, `devices`, `rules`, `incidents`) in MySQL.
   - Partition `device_events` monthly by `event_timestamp` — or offload high-volume raw telemetry to **TimescaleDB / InfluxDB / ClickHouse** with retention policies (e.g., 30 days hot, S3 cold archive).
3. **Horizontally Scaled WebSockets**
   - Multiple backend replicas cannot share in-memory `Set<WebSocketSession>`.
   - Publish `LiveUpdatePublisher` messages to **Redis Pub/Sub** (or RabbitMQ STOMP relay) so every backend node broadcasts updates to its connected browser clients.
4. **Rule Engine Caching**
   - Cache active rules in Redis/Caffeine and invalidate on `RULE_UPDATED` events instead of querying the `rules` table on every telemetry message.
5. **Observability**
   - Add Spring Boot Actuator + Micrometer + Prometheus metrics (`events.ingested.total`, `events.duplicate.total`, `events.delayed.total`, `incidents.created.total`, ingestion p99 latency) and visualize in Grafana.
6. **Leader Election for `DeviceHealthMonitor`**
   - When running multiple backend instances, coordinate the scheduled offline sweep using **ShedLock** (backed by MySQL/Redis) so only one instance executes each health cycle.
