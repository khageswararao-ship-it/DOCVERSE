CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    email TEXT UNIQUE NOT NULL,
    password_argon2id TEXT NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS devices (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_name TEXT NOT NULL,
    platform TEXT NOT NULL,
    public_key TEXT NOT NULL,
    revoked_at BIGINT,
    last_seen BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS relay_transfers (
    id TEXT PRIMARY KEY,
    receiver_code TEXT NOT NULL,
    total_bytes BIGINT NOT NULL,
    status TEXT NOT NULL,
    expires_at BIGINT NOT NULL
);
