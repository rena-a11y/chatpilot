import { db } from "./db.js";

export type Platform = "messenger" | "instagram";
export type Sender = "customer" | "human" | "auto_rule" | "ai_agent";
export type MatchType = "contains" | "exact" | "starts_with" | "regex" | "first_message";

export interface Page {
  id: string;
  platform: Platform;
  name: string;
  accessToken: string;
}

export interface Conversation {
  id: string;
  platform: Platform;
  pageId: string;
  userId: string;
  userName: string | null;
  lastMessageText: string | null;
  lastMessageAt: number;
  lastInboundAt: number | null;
  lastHumanAt: number | null;
  unread: number;
  botPaused: boolean;
  needsHuman: boolean;
  aiDisclosed: boolean;
}

export interface Message {
  id: number;
  conversationId: string;
  direction: "in" | "out";
  sender: Sender;
  text: string;
  createdAt: number;
}

export interface Rule {
  id: number;
  name: string;
  matchType: MatchType;
  pattern: string;
  response: string;
  platform: "all" | Platform;
  enabled: boolean;
  priority: number;
}

export interface Settings {
  autoRulesEnabled: boolean;
  /** off = never; when_away = only when no moderator is available; always = AI answers everything rules don't. */
  agentMode: "off" | "when_away" | "always";
  /** auto = available while the app is open (heartbeat) and inside business hours. */
  moderatorStatus: "auto" | "online" | "away";
  heartbeatTimeoutMinutes: number;
  businessHours: {
    enabled: boolean;
    timezone: string;
    start: string; // "09:00"
    end: string; // "18:00"
    days: number[]; // 0 = Sunday … 6 = Saturday
  };
  /** Seconds the AI agent waits (and lets a human jump in) before replying. Also batches rapid-fire messages. */
  agentReplyDelaySeconds: number;
  /** In when_away mode, the agent stays quiet in a conversation a human replied to within this many minutes. */
  humanGraceMinutes: number;
  businessName: string;
  businessInfo: string;
  agentInstructions: string;
  /** Prefixed to the first AI-written message in each conversation. Empty string disables it. */
  aiDisclosure: string;
  handoffMessage: string;
}

export const defaultSettings: Settings = {
  autoRulesEnabled: true,
  agentMode: "when_away",
  moderatorStatus: "auto",
  heartbeatTimeoutMinutes: 10,
  businessHours: { enabled: false, timezone: "Asia/Manila", start: "09:00", end: "18:00", days: [1, 2, 3, 4, 5] },
  agentReplyDelaySeconds: 20,
  humanGraceMinutes: 15,
  businessName: "Our business",
  businessInfo: "",
  agentInstructions: "Be friendly, concise and professional.",
  aiDisclosure: "Hi! You're chatting with our automated assistant while our team is away.",
  handoffMessage: "Thanks for your patience! I've passed this to our team and someone will get back to you as soon as possible.",
};

type Row = Record<string, unknown>;

// ---------- kv / settings ----------

function kvGet(key: string): string | undefined {
  const row = db.prepare("SELECT value FROM kv WHERE key = ?").get(key) as Row | undefined;
  return row?.value as string | undefined;
}

function kvSet(key: string, value: string): void {
  db.prepare("INSERT INTO kv (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value").run(key, value);
}

export function getSettings(): Settings {
  const raw = kvGet("settings");
  const stored = raw ? (JSON.parse(raw) as Partial<Settings>) : {};
  return {
    ...defaultSettings,
    ...stored,
    businessHours: { ...defaultSettings.businessHours, ...stored.businessHours },
  };
}

export function saveSettings(settings: Settings): Settings {
  kvSet("settings", JSON.stringify(settings));
  return settings;
}

export function getLastHeartbeat(): number {
  return Number(kvGet("lastHeartbeatAt") ?? 0);
}

export function recordHeartbeat(): void {
  kvSet("lastHeartbeatAt", String(Date.now()));
}

// ---------- pages ----------

function toPage(r: Row): Page {
  return { id: r.id as string, platform: r.platform as Platform, name: r.name as string, accessToken: r.access_token as string };
}

export function listPages(): Page[] {
  return (db.prepare("SELECT * FROM pages ORDER BY name").all() as Row[]).map(toPage);
}

export function getPage(id: string): Page | undefined {
  const r = db.prepare("SELECT * FROM pages WHERE id = ?").get(id) as Row | undefined;
  return r ? toPage(r) : undefined;
}

export function upsertPage(p: Page): void {
  db.prepare(
    `INSERT INTO pages (id, platform, name, access_token, created_at) VALUES (?, ?, ?, ?, ?)
     ON CONFLICT(id) DO UPDATE SET platform = excluded.platform, name = excluded.name, access_token = excluded.access_token`,
  ).run(p.id, p.platform, p.name, p.accessToken, Date.now());
}

export function deletePage(id: string): void {
  db.prepare("DELETE FROM pages WHERE id = ?").run(id);
}

// ---------- conversations ----------

function toConversation(r: Row): Conversation {
  return {
    id: r.id as string,
    platform: r.platform as Platform,
    pageId: r.page_id as string,
    userId: r.user_id as string,
    userName: (r.user_name as string | null) ?? null,
    lastMessageText: (r.last_message_text as string | null) ?? null,
    lastMessageAt: Number(r.last_message_at),
    lastInboundAt: r.last_inbound_at == null ? null : Number(r.last_inbound_at),
    lastHumanAt: r.last_human_at == null ? null : Number(r.last_human_at),
    unread: Number(r.unread),
    botPaused: Boolean(r.bot_paused),
    needsHuman: Boolean(r.needs_human),
    aiDisclosed: Boolean(r.ai_disclosed),
  };
}

export function conversationId(platform: Platform, pageId: string, userId: string): string {
  return `${platform}:${pageId}:${userId}`;
}

export function getConversation(id: string): Conversation | undefined {
  const r = db.prepare("SELECT * FROM conversations WHERE id = ?").get(id) as Row | undefined;
  return r ? toConversation(r) : undefined;
}

export function ensureConversation(platform: Platform, pageId: string, userId: string): Conversation {
  const id = conversationId(platform, pageId, userId);
  db.prepare(
    `INSERT INTO conversations (id, platform, page_id, user_id, last_message_at) VALUES (?, ?, ?, ?, ?)
     ON CONFLICT(id) DO NOTHING`,
  ).run(id, platform, pageId, userId, Date.now());
  return getConversation(id)!;
}

export function listConversations(since = 0): Conversation[] {
  return (
    db.prepare("SELECT * FROM conversations WHERE last_message_at > ? ORDER BY last_message_at DESC LIMIT 200").all(since) as Row[]
  ).map(toConversation);
}

const conversationColumns = {
  userName: "user_name",
  lastHumanAt: "last_human_at",
  unread: "unread",
  botPaused: "bot_paused",
  needsHuman: "needs_human",
  aiDisclosed: "ai_disclosed",
} as const;

export function updateConversation(
  id: string,
  patch: Partial<Pick<Conversation, keyof typeof conversationColumns>>,
): Conversation {
  for (const [key, value] of Object.entries(patch)) {
    const column = conversationColumns[key as keyof typeof conversationColumns];
    const dbValue = typeof value === "boolean" ? Number(value) : (value as string | number | null);
    db.prepare(`UPDATE conversations SET ${column} = ? WHERE id = ?`).run(dbValue, id);
  }
  return getConversation(id)!;
}

// ---------- messages ----------

function toMessage(r: Row): Message {
  return {
    id: Number(r.id),
    conversationId: r.conversation_id as string,
    direction: r.direction as "in" | "out",
    sender: r.sender as Sender,
    text: r.text as string,
    createdAt: Number(r.created_at),
  };
}

/** Stores a message and bumps the conversation. Returns undefined if `mid` was already stored (duplicate delivery). */
export function addMessage(m: {
  conversationId: string;
  direction: "in" | "out";
  sender: Sender;
  text: string;
  mid?: string | null;
  createdAt?: number;
}): Message | undefined {
  const createdAt = m.createdAt ?? Date.now();
  const result = db
    .prepare(
      "INSERT OR IGNORE INTO messages (conversation_id, direction, sender, text, mid, created_at) VALUES (?, ?, ?, ?, ?, ?)",
    )
    .run(m.conversationId, m.direction, m.sender, m.text, m.mid ?? null, createdAt);
  if (result.changes === 0) return undefined;

  if (m.direction === "in") {
    db.prepare(
      `UPDATE conversations SET last_message_text = ?, last_message_at = ?, last_inbound_at = ?, unread = unread + 1 WHERE id = ?`,
    ).run(m.text, createdAt, createdAt, m.conversationId);
  } else {
    db.prepare(`UPDATE conversations SET last_message_text = ?, last_message_at = ? WHERE id = ?`).run(
      m.text,
      createdAt,
      m.conversationId,
    );
  }
  return toMessage(db.prepare("SELECT * FROM messages WHERE id = ?").get(result.lastInsertRowid) as Row);
}

export function listMessages(conversationId: string, limit = 200): Message[] {
  const rows = db
    .prepare("SELECT * FROM messages WHERE conversation_id = ? ORDER BY created_at DESC, id DESC LIMIT ?")
    .all(conversationId, limit) as Row[];
  return rows.map(toMessage).reverse();
}

export function countMessages(conversationId: string, sender?: Sender): number {
  const row = sender
    ? db.prepare("SELECT COUNT(*) AS n FROM messages WHERE conversation_id = ? AND sender = ?").get(conversationId, sender)
    : db.prepare("SELECT COUNT(*) AS n FROM messages WHERE conversation_id = ?").get(conversationId);
  return Number((row as Row).n);
}

// ---------- rules ----------

function toRule(r: Row): Rule {
  return {
    id: Number(r.id),
    name: r.name as string,
    matchType: r.match_type as MatchType,
    pattern: r.pattern as string,
    response: r.response as string,
    platform: r.platform as Rule["platform"],
    enabled: Boolean(r.enabled),
    priority: Number(r.priority),
  };
}

export function listRules(): Rule[] {
  return (db.prepare("SELECT * FROM rules ORDER BY priority DESC, id ASC").all() as Row[]).map(toRule);
}

export function createRule(r: Omit<Rule, "id">): Rule {
  const result = db
    .prepare(
      "INSERT INTO rules (name, match_type, pattern, response, platform, enabled, priority, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
    )
    .run(r.name, r.matchType, r.pattern, r.response, r.platform, Number(r.enabled), r.priority, Date.now());
  return { ...r, id: Number(result.lastInsertRowid) };
}

export function updateRule(id: number, r: Omit<Rule, "id">): Rule | undefined {
  const result = db
    .prepare(
      "UPDATE rules SET name = ?, match_type = ?, pattern = ?, response = ?, platform = ?, enabled = ?, priority = ? WHERE id = ?",
    )
    .run(r.name, r.matchType, r.pattern, r.response, r.platform, Number(r.enabled), r.priority, id);
  return result.changes ? { ...r, id } : undefined;
}

export function deleteRule(id: number): void {
  db.prepare("DELETE FROM rules WHERE id = ?").run(id);
}
