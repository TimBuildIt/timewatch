CREATE TABLE server_account (
    id TEXT NOT NULL PRIMARY KEY,
    display_name TEXT NOT NULL,
    server_url TEXT,
    employee_id TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER
);

CREATE TABLE rate (
    id TEXT NOT NULL PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES server_account(id),
    name TEXT NOT NULL,
    hourly_cents INTEGER NOT NULL CHECK (hourly_cents >= 0),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    pending_sync INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE client (
    id TEXT NOT NULL PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES server_account(id),
    name TEXT NOT NULL,
    default_rate_id TEXT REFERENCES rate(id),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    pending_sync INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE project (
    id TEXT NOT NULL PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES server_account(id),
    client_id TEXT REFERENCES client(id),
    name TEXT NOT NULL,
    default_rate_id TEXT REFERENCES rate(id),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    pending_sync INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE task (
    id TEXT NOT NULL PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES server_account(id),
    name TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    pending_sync INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE time_entry (
    id TEXT NOT NULL PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES server_account(id),
    start_at INTEGER NOT NULL,
    end_at INTEGER,
    note TEXT NOT NULL DEFAULT '',
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    pending_sync INTEGER NOT NULL DEFAULT 1,
    -- Added in schema v2. hourly_rate_cents is a snapshot so later rate changes don't rewrite history.
    client_id TEXT REFERENCES client(id),
    project_id TEXT REFERENCES project(id),
    task_id TEXT REFERENCES task(id),
    rate_id TEXT REFERENCES rate(id),
    hourly_rate_cents INTEGER,
    CHECK (end_at IS NULL OR end_at >= start_at)
);

CREATE INDEX time_entry_account_start ON time_entry(account_id, start_at);

CREATE TABLE time_pause (
    id TEXT NOT NULL PRIMARY KEY,
    entry_id TEXT NOT NULL REFERENCES time_entry(id),
    start_at INTEGER NOT NULL,
    end_at INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted_at INTEGER,
    pending_sync INTEGER NOT NULL DEFAULT 1,
    CHECK (end_at IS NULL OR end_at >= start_at)
);

CREATE INDEX time_pause_entry ON time_pause(entry_id);

