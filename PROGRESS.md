# ChatPilot: progress notes

*Last updated: 2026-10-20*

## What it is

ChatPilot is an Android app plus a small server that answers customer DMs on Facebook Pages and Instagram for a business.

Why a server is needed:
- Meta only delivers Page and Instagram messages to a public HTTPS web address (a webhook), which a phone can't provide.
- The alternative, a phone bot that reads and taps the Facebook or Instagram apps, breaks Meta's terms and can get the Page restricted.

So the server receives and sends messages through Meta's official API, and the Android app is where moderators manage everything.

```
Customer ──DM──▶ Meta ──webhook──▶ Server ──▶ rules / Claude AI ──▶ Meta Send API ──▶ Customer
                                     ▲
                                     │ REST API (Bearer token)
                                     ▼
                              Android app (moderators)
```

## Features built

| Requested feature | How it works | Where |
|---|---|---|
| Auto-chatting on Facebook Pages (and Instagram) | Server receives each message by webhook and replies through Meta's Send API | `server/src/webhook.ts`, `server/src/engine.ts` |
| Auto-response settings | Rules match a keyword, an exact message, the start of a message, a regex, or a customer's first message. Highest priority wins. | App: *Auto-replies* tab |
| Smart chat suggestions | ✨ button gives 3 suggested replies. Typed text steers them (e.g. "say we're out of stock"). | App: chat screen |
| Chat summarizer | Overview, what the customer wants, mood, key details, open to-dos | App: chat screen, summary icon |
| Agent when no moderator is around | AI answers from the business info in Settings while you're away. It hands off and flags **Needs you** when it can't help or the customer wants a person. | App: *Settings → AI agent* |

### How a message is handled

1. **Rules first.** A matching auto-reply rule is sent immediately.
2. **AI agent next**, depending on the mode:
   - **Off:** never replies.
   - **When I'm away** (default): replies only when no moderator is available.
   - **Always:** replies to everything the rules don't cover.
3. **Delay before AI replies.** The agent waits 20 seconds first. A moderator can jump in, and a burst of messages gets a single reply.
4. **When you count as "available":**
   - your status is **Online**; or
   - your status is **Auto**, the app was open in the last 10 minutes, and it's within business hours (if those are turned on).
   - You can change status from the Inbox header.
5. **Human replies are detected.** If a person replies from Meta Business Suite or the Instagram app, the bot stays quiet in that chat for 15 minutes.

### Meta rules handled in the code

- **Automatic replies:** only within 24 hours of the customer's last message.
- **Moderator replies:** allowed for up to 7 days, using Meta's `HUMAN_AGENT` tag. Meta must approve the Human Agent feature for this.
- **AI disclosure:** the first AI-written message in each chat says it comes from an automated assistant.
- **Hand-off:** the agent passes refunds, complaints, account issues and sensitive topics to a person instead of guessing.

## What's verified

- **Server, local test:** passed with fake signed webhook calls.
  - Unsigned requests were rejected.
  - A duplicate message was ignored.
  - A keyword rule matched.
  - The settings and status endpoints worked.
- **Android app:** compiled successfully (inside Docker, since this PC has no Android SDK). APK: `ChatPilot-debug.apk`.

## Not yet tested

- The app running on a real phone.
- Real Facebook / Instagram accounts.
- The AI features (suggestions, summaries, agent replies). No Anthropic API key has been set up yet.

## Next steps

1. **Server environment.** Copy `server/.env.example` to `server/.env` and fill in:
   - `META_APP_ID`
   - `META_APP_SECRET`
   - `META_VERIFY_TOKEN`
   - `ANTHROPIC_API_KEY`
   - `APP_API_TOKEN` (the password the app uses)
2. **Run the server on public HTTPS.**
   - For testing: `npm run dev`, plus `ngrok http 3000` or `cloudflared tunnel --url http://localhost:3000`.
   - For production: deploy `server/Dockerfile` and mount a volume at `/data`.
3. **Meta app** at developers.facebook.com:
   1. Create a **Business** app and add the Messenger product (and Instagram).
   2. Point the webhook at `https://<server>/webhook` with your verify token.
   3. Subscribe to `messages` and `message_echoes`.
   4. Subscribe the Page to the app.
   5. Generate a Page access token. Use a System User token for production, because ordinary user tokens expire.
4. **Instagram.** The account must be a Professional account linked to the Page. In the Instagram app, turn on *Settings → Messages → Connected tools → Allow access to messages*.
5. **Install the app.** Install `ChatPilot-debug.apk` (or run the `android/` folder from Android Studio). Then go to Settings:
   1. Enter the server URL and `APP_API_TOKEN`.
   2. Add the Page.
   3. Fill in **What the AI knows**.
6. **End-to-end test.** Message the Page from a test account and check that rules, the AI agent, suggestions and summaries all work.
7. **Go live.** Submit Meta App Review and Business Verification so real customers (not just app testers) can message the bot.

## Known limitations / possible improvements

- **Notifications:** with the app closed, Android allows a check for new messages only every 15 minutes. Firebase Cloud Messaging push would give instant alerts.
- **Logins:** all moderators share one API token. Per-user logins would show who replied.
- **Server restarts:** data is in SQLite, and AI replies that are still waiting are held in memory, so a restart drops them. Postgres plus a job queue would fix this and allow scaling.
- **Images:** the AI can't see photos or stickers customers send. They show up as `[sent image]`.
- **Cost:** each suggestion, summary or agent reply is one paid Claude API call (`claude-opus-5-5` by default; change it with `CLAUDE_MODEL`).

## Open questions to decide

- Where to host the server (Railway, Render, Fly.io, a VPS…)?
- Do you need instant push notifications (Firebase)?
- Do you need separate logins for each moderator?
- What business info, FAQ and tone should the AI use?

## File map

```
meta-chat-bot/
├── README.md               Full setup guide and API reference
├── PROGRESS.md             This file
├── ChatPilot-debug.apk     Test build of the Android app
├── server/                 Node.js + TypeScript (Express, SQLite, Claude SDK)
│   ├── .env.example
│   ├── Dockerfile
│   └── src/
│       ├── index.ts        App entry point, error handling
│       ├── webhook.ts      Meta webhook (signature check, echoes, duplicates)
│       ├── engine.ts       Rules, moderator availability, AI agent timing, 24h window
│       ├── ai.ts           Claude: suggestions, summaries, agent replies
│       ├── meta.ts         Graph API send + profile lookup
│       ├── api.ts          REST API for the app
│       ├── store.ts        Data access + default settings
│       └── db.ts           SQLite schema
└── android/                Kotlin + Jetpack Compose (open in Android Studio)
    └── app/src/main/java/com/pandr/chatpilot/
        ├── MainActivity.kt         Navigation + presence heartbeat
        ├── ChatPilotApp.kt         Notification channel, background checks
        ├── data/                   API client, models, saved connection settings
        ├── work/UpdatesWorker.kt   Background notifications
        └── ui/                     inbox/, chat/, rules/, settings/, theme/
```
