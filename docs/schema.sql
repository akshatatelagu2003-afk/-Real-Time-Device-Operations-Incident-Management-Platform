-- ============================================================
-- Device Operations Platform - MySQL 8.0 Database Schema
-- ============================================================
CREATE DATABASE IF NOT EXISTS device_ops_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE device_ops_db;

-- 1. Users (Operators & Admins)
CREATE TABLE IF NOT EXISTS users (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    username        VARCHAR(60)  NOT NULL,
    email           VARCHAR(120) NOT NULL,
    full_name       VARCHAR(120) NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    role            VARCHAR(20)  NOT NULL DEFAULT 'OPERATOR',
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    last_login_at   DATETIME(3)  NULL,
    CONSTRAINT uk_users_username UNIQUE (username),
    CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE=InnoDB;

-- 2. Devices (Industrial Machines / IoT Endpoints)
CREATE TABLE IF NOT EXISTS devices (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    device_id             VARCHAR(64)    NOT NULL,
    device_name           VARCHAR(120)   NOT NULL,
    location              VARCHAR(160)   NOT NULL,
    device_type           VARCHAR(80)    NOT NULL DEFAULT 'Industrial Sensor',
    status                VARCHAR(20)    NOT NULL DEFAULT 'OFFLINE',
    current_temperature   DOUBLE         NULL,
    firmware_version      VARCHAR(40)    NULL,
    last_seen             DATETIME(3)    NULL,
    last_event_timestamp  DATETIME(3)    NULL,
    offline_since         DATETIME(3)    NULL,
    created_at            DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at            DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_devices_device_id UNIQUE (device_id),
    INDEX idx_devices_status (status),
    INDEX idx_devices_last_seen (last_seen)
) ENGINE=InnoDB;

-- 3. Events (Ingested Device Telemetry & Alerts)
CREATE TABLE IF NOT EXISTS device_events (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id          VARCHAR(100) NOT NULL,
    device_pk         BIGINT       NOT NULL,
    device_id         VARCHAR(64)  NOT NULL,
    event_type        VARCHAR(20)  NOT NULL,
    event_timestamp   DATETIME(3)  NOT NULL,
    received_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    payload           TEXT         NOT NULL,
    temperature       DOUBLE       NULL,
    is_delayed        BOOLEAN      NOT NULL DEFAULT FALSE,
    out_of_order      BOOLEAN      NOT NULL DEFAULT FALSE,
    delay_ms          BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uk_device_events_event_id UNIQUE (event_id),
    CONSTRAINT fk_events_device FOREIGN KEY (device_pk) REFERENCES devices(id) ON DELETE CASCADE,
    INDEX idx_events_device_id (device_id),
    INDEX idx_events_type (event_type),
    INDEX idx_events_timestamp (event_timestamp DESC),
    INDEX idx_events_received_at (received_at DESC)
) ENGINE=InnoDB;

-- 4. Rules (Configurable Alerting Rules)
CREATE TABLE IF NOT EXISTS rules (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    name             VARCHAR(120) NOT NULL,
    description      VARCHAR(500) NULL,
    rule_type        VARCHAR(30)  NOT NULL,
    operator         VARCHAR(10)  NOT NULL DEFAULT 'GT',
    threshold_value  DOUBLE       NULL,
    condition_value  VARCHAR(120) NULL,
    severity         VARCHAR(20)  NOT NULL DEFAULT 'HIGH',
    enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    INDEX idx_rules_enabled_type (enabled, rule_type)
) ENGINE=InnoDB;

-- 5. Incidents (Auto-Generated Alerts & Operator Workflow)
CREATE TABLE IF NOT EXISTS incidents (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    incident_code      VARCHAR(40)  NOT NULL,
    device_pk          BIGINT       NOT NULL,
    device_id          VARCHAR(64)  NOT NULL,
    rule_id            BIGINT       NULL,
    trigger_event_id   VARCHAR(100) NULL,
    incident_type      VARCHAR(40)  NOT NULL,
    title              VARCHAR(160) NOT NULL,
    description        VARCHAR(600) NOT NULL,
    severity           VARCHAR(20)  NOT NULL,
    status             VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    active_dedup_key   VARCHAR(120) NULL,
    occurrence_count   INT          NOT NULL DEFAULT 1,
    last_trigger_value VARCHAR(120) NULL,
    created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    last_triggered_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    acknowledged_by    VARCHAR(80)  NULL,
    acknowledged_at    DATETIME(3)  NULL,
    resolved_by        VARCHAR(80)  NULL,
    resolved_at        DATETIME(3)  NULL,
    resolution_notes   VARCHAR(600) NULL,
    CONSTRAINT uk_incidents_code UNIQUE (incident_code),
    -- Enforces at most one OPEN/ACKNOWLEDGED incident per (device, rule)
    -- Multiple RESOLVED incidents have active_dedup_key = NULL (allowed in MySQL & H2)
    CONSTRAINT uk_incidents_active_dedup UNIQUE (active_dedup_key),
    CONSTRAINT fk_incidents_device FOREIGN KEY (device_pk) REFERENCES devices(id) ON DELETE CASCADE,
    CONSTRAINT fk_incidents_rule FOREIGN KEY (rule_id) REFERENCES rules(id) ON DELETE SET NULL,
    INDEX idx_incidents_status (status),
    INDEX idx_incidents_severity (severity),
    INDEX idx_incidents_device_id (device_id),
    INDEX idx_incidents_created_at (created_at DESC)
) ENGINE=InnoDB;
