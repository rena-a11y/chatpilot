import Anthropic from "@anthropic-ai/sdk";
import express, { type NextFunction, type Request, type Response } from "express";
import { ZodError } from "zod";
import { AiUnavailableError } from "./ai.js";
import { apiRouter } from "./api.js";
import { config } from "./config.js";
import { SendError } from "./engine.js";
import { MetaApiError } from "./meta.js";
import { webhookRouter } from "./webhook.js";

const app = express();
app.disable("x-powered-by");

app.get("/health", (_req, res) => {
  res.json({ ok: true });
});
app.use("/webhook", webhookRouter);
app.use("/api", apiRouter);

app.use((err: unknown, _req: Request, res: Response, _next: NextFunction) => {
  if (err instanceof ZodError) {
    res.status(400).json({ error: err.issues.map((i) => `${i.path.join(".")}: ${i.message}`).join("; ") });
  } else if (err instanceof SendError) {
    res.status(err.status).json({ error: err.message });
  } else if (err instanceof MetaApiError) {
    res.status(502).json({ error: `Meta: ${err.message}` });
  } else if (err instanceof AiUnavailableError) {
    res.status(503).json({ error: err.message });
  } else if (err instanceof Anthropic.RateLimitError) {
    res.status(503).json({ error: "The AI is busy right now. Try again in a moment." });
  } else if (err instanceof Anthropic.APIError) {
    console.error("[claude]", err.status, err.message);
    res.status(502).json({ error: "AI service error" });
  } else {
    console.error(err);
    res.status(500).json({ error: "Internal server error" });
  }
});

app.listen(config.port, () => {
  console.log(`ChatPilot server listening on :${config.port}`);
});
