import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import { config } from "./config.js";

fs.mkdirSync(path.dirname(config.dbPath), { recursive: true });

export const db = new DatabaseSync(config.dbPath);

db.exec(`
  PRAGMA journal_mode = WAL;

  CREATE TABLE IF NOT EXISTS pages (
    id           TEXT PRIMARY KEY,          -- Facebook Page ID or Instagram professional account ID
    platform     TEXT NOT NULL,             -- 'messenger' | 'instagram'
    name         TEXT NOT NULL,
    access_token TEXT NOT NULL,             -- Page access token
    created_at   INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS conversations (
    id                TEXT PRIMARY KEY,     -- '<platform>:<pageId>:<userId>'
    platform          TEXT NOT NULL,
    page_id           TEXT NOT NULL,
    user_id           TEXT NOT NULL,
    user_name         TEXT,
    last_message_text TEXT,
    last_message_at   INTEGER NOT NULL,
    last_inbound_at   INTEGER,
    last_human_at     INTEGER,
    unread            INTEGER NOT NULL DEFAULT 0,
    bot_paused        INTEGER NOT NULL DEFAULT 0,
    needs_human       INTEGER NOT NULL DEFAULT 0,
    ai_disclosed      INTEGER NOT NULL DEFAULT 0
  );

  CREATE TABLE IF NOT EXISTS messages (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    conversation_id TEXT NOT NULL REFERENCES conversations(id),
    direction       TEXT NOT NULL,          -- 'in' | 'out'
    sender          TEXT NOT NULL,          -- 'customer' | 'human' | 'auto_rule' | 'ai_agent'
    text            TEXT NOT NULL,
    mid             TEXT UNIQUE,            -- Meta message id, used to drop duplicate webhook deliveries
    created_at      INTEGER NOT NULL
  );
  CREATE INDEX IF NOT EXISTS idx_messages_convo ON messages(conversation_id, created_at);

  CREATE TABLE IF NOT EXISTS rules (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    name       TEXT NOT NULL,
    match_type TEXT NOT NULL,               -- 'contains' | 'exact' | 'starts_with' | 'regex' | 'first_message'
    pattern    TEXT NOT NULL DEFAULT '',
    response   TEXT NOT NULL,
    platform   TEXT NOT NULL DEFAULT 'all', -- 'all' | 'messenger' | 'instagram'
    enabled    INTEGER NOT NULL DEFAULT 1,
    priority   INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS kv (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
  );
`);
