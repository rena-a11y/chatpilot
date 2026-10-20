import express, { Router } from "express";
import { config } from "./config.js";
import { handleInbound } from "./engine.js";
import { fetchUserName, verifySignature } from "./meta.js";
import { addMessage, ensureConversation, getPage, updateConversation, type Platform } from "./store.js";

interface MessagingEvent {
  sender: { id: string };
  recipient: { id: string };
  timestamp: number;
  message?: {
    mid: string;
    text?: string;
    is_echo?: boolean;
    app_id?: number;
    is_deleted?: boolean;
    attachments?: { type: string }[];
  };
}

interface WebhookBody {
  object: string;
  entry?: { id: string; messaging?: MessagingEvent[] }[];
}

export const webhookRouter = Router();

// Meta calls this once when you save the webhook URL in the app dashboard.
webhookRouter.get("/", (req, res) => {
  if (req.query["hub.mode"] === "subscribe" && req.query["hub.verify_token"] === config.metaVerifyToken) {
    res.status(200).send(String(req.query["hub.challenge"]));
  } else {
    res.sendStatus(403);
  }
});

webhookRouter.post("/", express.raw({ type: "*/*", limit: "2mb" }), (req, res) => {
  const raw = req.body as Buffer;
  if (!Buffer.isBuffer(raw) || !verifySignature(raw, req.header("x-hub-signature-256"))) {
    res.sendStatus(401);
    return;
  }
  // Acknowledge immediately; Meta retries (and eventually disables the webhook) if we're slow.
  res.sendStatus(200);

  const body = JSON.parse(raw.toString("utf8")) as WebhookBody;
  const platform: Platform | null =
    body.object === "page" ? "messenger" : body.object === "instagram" ? "instagram" : null;
  if (!platform) return;
  for (const entry of body.entry ?? []) {
    for (const event of entry.messaging ?? []) {
      processEvent(platform, event).catch((err) => console.error("[webhook] failed to process event:", err));
    }
  }
});

async function processEvent(platform: Platform, event: MessagingEvent): Promise<void> {
  const msg = event.message;
  if (!msg || msg.is_deleted) return;

  const text = msg.text ?? (msg.attachments?.length ? `[sent ${msg.attachments.map((a) => a.type).join(", ")}]` : "");
  if (!text) return;

  if (msg.is_echo) {
    // A message the business sent. If it came from another tool (Meta Business Suite, the Instagram app),
    // a person is handling this chat, so record it as a human reply.
    if (config.metaAppId && String(msg.app_id) === config.metaAppId) return; // our own send
    const convo = ensureConversation(platform, event.sender.id, event.recipient.id);
    const stored = addMessage({
      conversationId: convo.id,
      direction: "out",
      sender: "human",
      text,
      mid: msg.mid,
      createdAt: event.timestamp,
    });
    if (stored) updateConversation(convo.id, { lastHumanAt: Date.now(), needsHuman: false });
    return;
  }

  const pageId = event.recipient.id;
  const convo = ensureConversation(platform, pageId, event.sender.id);
  const stored = addMessage({
    conversationId: convo.id,
    direction: "in",
    sender: "customer",
    text,
    mid: msg.mid,
    createdAt: event.timestamp,
  });
  if (!stored) return; // duplicate delivery

  const page = getPage(pageId);
  if (page && !convo.userName) {
    const name = await fetchUserName(page, event.sender.id);
    if (name) updateConversation(convo.id, { userName: name });
  }
  await handleInbound(convo.id, text);
}
