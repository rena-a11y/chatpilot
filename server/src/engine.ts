import { agentReply, AiUnavailableError } from "./ai.js";
import { sendText, type SendOptions } from "./meta.js";
import {
  addMessage,
  countMessages,
  getConversation,
  getLastHeartbeat,
  getPage,
  getSettings,
  listMessages,
  listRules,
  updateConversation,
  type Conversation,
  type Rule,
  type Sender,
  type Settings,
} from "./store.js";

const HOUR = 60 * 60 * 1000;

export class SendError extends Error {
  constructor(
    message: string,
    readonly status = 400,
  ) {
    super(message);
  }
}

// ---------- moderator presence ----------

function minutesOfDay(hhmm: string): number {
  const [h, m] = hhmm.split(":").map(Number);
  return h * 60 + (m || 0);
}

export function withinBusinessHours(s: Settings, now = new Date()): boolean {
  const bh = s.businessHours;
  if (!bh.enabled) return true;
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: bh.timezone,
    weekday: "short",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).formatToParts(now);
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? "";
  const day = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"].indexOf(get("weekday"));
  const minute = Number(get("hour")) * 60 + Number(get("minute"));
  const start = minutesOfDay(bh.start);
  const end = minutesOfDay(bh.end);
  const inWindow = start <= end ? minute >= start && minute < end : minute >= start || minute < end; // overnight shifts
  return bh.days.includes(day) && inWindow;
}

export function moderatorAvailable(s: Settings = getSettings()): boolean {
  if (s.moderatorStatus === "online") return true;
  if (s.moderatorStatus === "away") return false;
  const heartbeatFresh = Date.now() - getLastHeartbeat() < s.heartbeatTimeoutMinutes * 60_000;
  return heartbeatFresh && withinBusinessHours(s);
}

function agentShouldReply(s: Settings, convo: Conversation): boolean {
  if (convo.botPaused) return false;
  if (s.agentMode === "always") return true;
  if (s.agentMode === "off") return false;
  const humanRecentlyActive = convo.lastHumanAt != null && Date.now() - convo.lastHumanAt < s.humanGraceMinutes * 60_000;
  return !moderatorAvailable(s) && !humanRecentlyActive;
}

// ---------- auto-response rules ----------

export function ruleMatches(rule: Rule, text: string, isFirstMessage: boolean): boolean {
  const t = text.trim().toLowerCase();
  const p = rule.pattern.trim().toLowerCase();
  switch (rule.matchType) {
    case "first_message":
      return isFirstMessage;
    case "exact":
      return t === p;
    case "starts_with":
      return p !== "" && t.startsWith(p);
    case "contains":
      // Comma-separated keywords: "price, how much, cost"
      return p.split(",").map((k) => k.trim()).some((k) => k !== "" && t.includes(k));
    case "regex":
      try {
        return new RegExp(rule.pattern, "i").test(text);
      } catch {
        return false;
      }
  }
}

function findRule(convo: Conversation, text: string): Rule | undefined {
  const isFirst = countMessages(convo.id, "customer") === 1;
  return listRules().find(
    (r) => r.enabled && (r.platform === "all" || r.platform === convo.platform) && ruleMatches(r, text, isFirst),
  );
}

// ---------- sending ----------

async function deliver(convo: Conversation, text: string, sender: Sender, opts: SendOptions = {}): Promise<void> {
  const page = getPage(convo.pageId);
  if (!page) throw new SendError(`Page ${convo.pageId} is not connected. Add it under Settings → Pages.`, 409);
  const mids = await sendText(page, convo.userId, text, opts);
  // Store under the first message id so the webhook echo of our own send is recognised as a duplicate.
  addMessage({ conversationId: convo.id, direction: "out", sender, text, mid: mids[0] });
}

/** A moderator replying from the app. Enforces Meta's messaging window. */
export async function sendFromHuman(conversationId: string, text: string): Promise<Conversation> {
  const convo = getConversation(conversationId);
  if (!convo) throw new SendError("Conversation not found", 404);
  const sinceInbound = convo.lastInboundAt == null ? Infinity : Date.now() - convo.lastInboundAt;
  if (sinceInbound > 7 * 24 * HOUR) {
    throw new SendError("The customer last wrote more than 7 days ago, so Meta doesn't allow a reply until they message again.", 422);
  }
  // Standard replies are allowed for 24h; after that a person may reply for up to 7 days with the HUMAN_AGENT tag.
  await deliver(convo, text, "human", sinceInbound > 24 * HOUR ? { tag: "HUMAN_AGENT" } : {});
  cancelPendingAgentReply(convo.id);
  return updateConversation(convo.id, { lastHumanAt: Date.now(), needsHuman: false, unread: 0 });
}

// ---------- inbound pipeline ----------

const pendingAgentReplies = new Map<string, NodeJS.Timeout>();
const agentRunning = new Set<string>();

function cancelPendingAgentReply(conversationId: string): void {
  clearTimeout(pendingAgentReplies.get(conversationId));
  pendingAgentReplies.delete(conversationId);
}

/** Called for every new customer message. Rules answer instantly; otherwise the AI agent may answer after a delay. */
export async function handleInbound(conversationId: string, text: string): Promise<void> {
  const s = getSettings();
  const convo = getConversation(conversationId);
  if (!convo || convo.botPaused) return;

  if (s.autoRulesEnabled) {
    const rule = findRule(convo, text);
    if (rule) {
      await deliver(convo, rule.response, "auto_rule");
      return;
    }
  }

  if (agentShouldReply(s, convo)) scheduleAgentReply(conversationId, s.agentReplyDelaySeconds);
}

function scheduleAgentReply(conversationId: string, delaySeconds: number): void {
  // Restarting the timer on every new message batches "hi" / "quick question" / "do you ship to Cebu?" into one reply.
  cancelPendingAgentReply(conversationId);
  const timer = setTimeout(() => {
    pendingAgentReplies.delete(conversationId);
    runAgent(conversationId).catch((err) => console.error(`[agent] ${conversationId}:`, err));
  }, Math.max(delaySeconds, 2) * 1000);
  pendingAgentReplies.set(conversationId, timer);
}

async function runAgent(conversationId: string): Promise<void> {
  if (agentRunning.has(conversationId)) {
    scheduleAgentReply(conversationId, 5);
    return;
  }
  agentRunning.add(conversationId);
  try {
    const s = getSettings();
    const convo = getConversation(conversationId);
    // Re-check: a moderator may have come online or replied while we waited.
    if (!convo || !agentShouldReply(s, convo)) return;
    const history = listMessages(conversationId, 60);
    if (history.at(-1)?.sender !== "customer") return; // already answered

    let decision;
    try {
      decision = await agentReply(s, convo, history);
    } catch (err) {
      if (!(err instanceof AiUnavailableError)) throw err;
      decision = { reply: s.handoffMessage, handoff: true, handoffReason: err.message };
    }

    // If the customer wrote again while Claude was thinking, answer the newer messages instead.
    if (listMessages(conversationId, 1).at(-1)?.id !== history.at(-1)?.id) {
      scheduleAgentReply(conversationId, 2);
      return;
    }

    let reply = decision.reply.trim() || s.handoffMessage;
    const fresh = getConversation(conversationId)!;
    if (fresh.botPaused) return;
    if (!fresh.aiDisclosed && s.aiDisclosure.trim()) reply = `${s.aiDisclosure.trim()}\n\n${reply}`;
    await deliver(fresh, reply, "ai_agent");
    updateConversation(conversationId, { aiDisclosed: true });
    if (decision.handoff) {
      updateConversation(conversationId, { needsHuman: true, botPaused: true });
      console.log(`[agent] handed off ${conversationId}: ${decision.handoffReason}`);
    }
  } finally {
    agentRunning.delete(conversationId);
  }
}
