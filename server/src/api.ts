import crypto from "node:crypto";
import express, { Router, type NextFunction, type Request, type Response } from "express";
import { z } from "zod";
import { suggestReplies, summarize } from "./ai.js";
import { config } from "./config.js";
import { moderatorAvailable, sendFromHuman } from "./engine.js";
import {
  createRule,
  deletePage,
  deleteRule,
  getConversation,
  getLastHeartbeat,
  getSettings,
  listConversations,
  listMessages,
  listPages,
  listRules,
  recordHeartbeat,
  saveSettings,
  updateConversation,
  updateRule,
  upsertPage,
} from "./store.js";

export const apiRouter = Router();
apiRouter.use(express.json({ limit: "1mb" }));

// Every app request carries "Authorization: Bearer <APP_API_TOKEN>".
apiRouter.use((req: Request, res: Response, next: NextFunction) => {
  const given = Buffer.from(req.header("authorization")?.replace(/^Bearer\s+/i, "") ?? "");
  const expected = Buffer.from(config.appApiToken);
  if (given.length !== expected.length || !crypto.timingSafeEqual(given, expected)) {
    res.status(401).json({ error: "Invalid API token" });
    return;
  }
  next();
});

function presence() {
  const s = getSettings();
  return { status: s.moderatorStatus, available: moderatorAvailable(s), lastHeartbeatAt: getLastHeartbeat() };
}

function requireConversation(req: Request, res: Response) {
  const convo = getConversation(String(req.params.id));
  if (!convo) res.status(404).json({ error: "Conversation not found" });
  return convo;
}

// ---------- conversations ----------

apiRouter.get("/conversations", (req, res) => {
  res.json(listConversations(Number(req.query.since ?? 0)));
});

apiRouter.get("/conversations/:id", (req, res) => {
  const convo = requireConversation(req, res);
  if (convo) res.json(convo);
});

apiRouter.get("/conversations/:id/messages", (req, res) => {
  const convo = requireConversation(req, res);
  if (convo) res.json(listMessages(convo.id, 300));
});

apiRouter.post("/conversations/:id/read", (req, res) => {
  const convo = requireConversation(req, res);
  if (convo) res.json(updateConversation(convo.id, { unread: 0 }));
});

apiRouter.post("/conversations/:id/send", async (req, res) => {
  const { text } = z.object({ text: z.string().trim().min(1) }).parse(req.body);
  res.json(await sendFromHuman(String(req.params.id), text));
});

// Take over (pause the bot) or hand the conversation back to the bot.
apiRouter.post("/conversations/:id/bot", (req, res) => {
  const { paused } = z.object({ paused: z.boolean() }).parse(req.body);
  const convo = requireConversation(req, res);
  if (convo) {
    res.json(updateConversation(convo.id, paused ? { botPaused: true } : { botPaused: false, needsHuman: false }));
  }
});

apiRouter.post("/conversations/:id/suggest", async (req, res) => {
  const { hint } = z.object({ hint: z.string().nullish() }).parse(req.body ?? {});
  const convo = requireConversation(req, res);
  if (!convo) return;
  const suggestions = await suggestReplies(getSettings(), convo, listMessages(convo.id, 60), hint ?? undefined);
  res.json({ suggestions });
});

apiRouter.post("/conversations/:id/summarize", async (req, res) => {
  const convo = requireConversation(req, res);
  if (convo) res.json(await summarize(getSettings(), convo, listMessages(convo.id, 300)));
});

// ---------- auto-response rules ----------

const RuleInput = z.object({
  name: z.string().trim().min(1),
  matchType: z.enum(["contains", "exact", "starts_with", "regex", "first_message"]),
  pattern: z.string().default(""),
  response: z.string().trim().min(1),
  platform: z.enum(["all", "messenger", "instagram"]).default("all"),
  enabled: z.boolean().default(true),
  priority: z.number().int().default(0),
});

apiRouter.get("/rules", (_req, res) => {
  res.json(listRules());
});

apiRouter.post("/rules", (req, res) => {
  res.status(201).json(createRule(RuleInput.parse(req.body)));
});

apiRouter.put("/rules/:id", (req, res) => {
  const rule = updateRule(Number(req.params.id), RuleInput.parse(req.body));
  if (rule) res.json(rule);
  else res.status(404).json({ error: "Rule not found" });
});

apiRouter.delete("/rules/:id", (req, res) => {
  deleteRule(Number(req.params.id));
  res.status(204).end();
});

// ---------- settings & presence ----------

function isTimeZone(tz: string): boolean {
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: tz });
    return true;
  } catch {
    return false;
  }
}

const SettingsInput = z.object({
  autoRulesEnabled: z.boolean(),
  agentMode: z.enum(["off", "when_away", "always"]),
  moderatorStatus: z.enum(["auto", "online", "away"]),
  heartbeatTimeoutMinutes: z.number().int().min(1).max(24 * 60),
  businessHours: z.object({
    enabled: z.boolean(),
    timezone: z.string().refine(isTimeZone, "Unknown time zone"),
    start: z.string().regex(/^\d{2}:\d{2}$/, "Use HH:MM"),
    end: z.string().regex(/^\d{2}:\d{2}$/, "Use HH:MM"),
    days: z.array(z.number().int().min(0).max(6)),
  }),
  agentReplyDelaySeconds: z.number().int().min(0).max(3600),
  humanGraceMinutes: z.number().int().min(0).max(24 * 60),
  businessName: z.string(),
  businessInfo: z.string().max(100_000),
  agentInstructions: z.string().max(10_000),
  aiDisclosure: z.string(),
  handoffMessage: z.string().min(1),
});

apiRouter.get("/settings", (_req, res) => {
  res.json(getSettings());
});

apiRouter.put("/settings", (req, res) => {
  res.json(saveSettings(SettingsInput.parse(req.body)));
});

apiRouter.get("/presence", (_req, res) => {
  res.json(presence());
});

// The app pings this every minute while it's open; in "auto" status that's what makes the moderator "online".
apiRouter.post("/presence/heartbeat", (_req, res) => {
  recordHeartbeat();
  res.json(presence());
});

apiRouter.put("/presence", (req, res) => {
  const { status } = z.object({ status: z.enum(["auto", "online", "away"]) }).parse(req.body);
  saveSettings({ ...getSettings(), moderatorStatus: status });
  res.json(presence());
});

// ---------- connected Pages / Instagram accounts ----------

apiRouter.get("/pages", (_req, res) => {
  res.json(listPages().map(({ accessToken, ...p }) => ({ ...p, hasToken: accessToken.length > 0 })));
});

apiRouter.post("/pages", (req, res) => {
  const page = z
    .object({
      id: z.string().trim().regex(/^\d+$/, "Use the numeric Page / Instagram account ID"),
      platform: z.enum(["messenger", "instagram"]),
      name: z.string().trim().min(1),
      accessToken: z.string().trim().min(10),
    })
    .parse(req.body);
  upsertPage(page);
  res.status(201).json({ id: page.id, platform: page.platform, name: page.name, hasToken: true });
});

apiRouter.delete("/pages/:id", (req, res) => {
  deletePage(String(req.params.id));
  res.status(204).end();
});
