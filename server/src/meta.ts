import crypto from "node:crypto";
import { config } from "./config.js";
import type { Page, Platform } from "./store.js";

const GRAPH = `https://graph.facebook.com/${config.graphVersion}`;

/** Meta signs every webhook POST with the app secret; reject anything that doesn't match. */
export function verifySignature(rawBody: Buffer, header: string | undefined): boolean {
  if (!header?.startsWith("sha256=")) return false;
  const expected = crypto.createHmac("sha256", config.metaAppSecret).update(rawBody).digest("hex");
  const given = header.slice("sha256=".length);
  return given.length === expected.length && crypto.timingSafeEqual(Buffer.from(given), Buffer.from(expected));
}

export class MetaApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: number,
  ) {
    super(message);
  }
}

async function graph<T>(path: string, accessToken: string, init?: { method?: string; body?: unknown }): Promise<T> {
  const url = new URL(`${GRAPH}/${path}`);
  url.searchParams.set("access_token", accessToken);
  const res = await fetch(url, {
    method: init?.method ?? "GET",
    headers: init?.body ? { "Content-Type": "application/json" } : undefined,
    body: init?.body ? JSON.stringify(init.body) : undefined,
  });
  const json = (await res.json().catch(() => ({}))) as { error?: { message: string; code?: number } } & T;
  if (!res.ok || json.error) {
    throw new MetaApiError(json.error?.message ?? `Graph API ${res.status}`, res.status, json.error?.code);
  }
  return json;
}

// Instagram caps a DM at 1000 characters, Messenger at 2000.
const maxLength: Record<Platform, number> = { instagram: 1000, messenger: 2000 };

function splitText(text: string, limit: number): string[] {
  const parts: string[] = [];
  let rest = text.trim();
  while (rest.length > limit) {
    let cut = rest.lastIndexOf("\n", limit);
    if (cut < limit / 2) cut = rest.lastIndexOf(" ", limit);
    if (cut < limit / 2) cut = limit;
    parts.push(rest.slice(0, cut).trim());
    rest = rest.slice(cut).trim();
  }
  if (rest) parts.push(rest);
  return parts;
}

export interface SendOptions {
  /** HUMAN_AGENT lets a person reply up to 7 days after the customer's last message (requires the Human Agent permission). */
  tag?: "HUMAN_AGENT";
}

/** Sends a text DM via the Messenger Platform (works for both Messenger and Instagram). Returns the message ids. */
export async function sendText(page: Page, recipientId: string, text: string, opts: SendOptions = {}): Promise<string[]> {
  const ids: string[] = [];
  for (const part of splitText(text, maxLength[page.platform])) {
    const body: Record<string, unknown> = {
      recipient: { id: recipientId },
      message: { text: part },
      messaging_type: opts.tag ? "MESSAGE_TAG" : "RESPONSE",
    };
    if (opts.tag) body.tag = opts.tag;
    const res = await graph<{ message_id: string }>("me/messages", page.accessToken, { method: "POST", body });
    ids.push(res.message_id);
  }
  return ids;
}

/** Best-effort display name lookup for a customer; returns null if the profile isn't readable. */
export async function fetchUserName(page: Page, userId: string): Promise<string | null> {
  try {
    if (page.platform === "instagram") {
      const p = await graph<{ name?: string; username?: string }>(`${userId}?fields=name,username`, page.accessToken);
      return p.name || (p.username ? `@${p.username}` : null);
    }
    const p = await graph<{ first_name?: string; last_name?: string }>(`${userId}?fields=first_name,last_name`, page.accessToken);
    return [p.first_name, p.last_name].filter(Boolean).join(" ") || null;
  } catch {
    return null;
  }
}
