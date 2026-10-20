# ChatPilot: AI chat assistant for Facebook Pages & Instagram

An Android app plus a small server that answers customer DMs on **Facebook Messenger** and **Instagram Direct** for your business.

| Feature | Where it lives |
|---|---|
| **Auto-chatting for Facebook Pages** (and Instagram) | Server receives messages from Meta's webhook and replies through the official Send API |
| **Auto-response rules** (keyword, exact, starts-with, regex, welcome message) | App → *Auto-replies* tab |
| **Smart chat**: three AI-suggested replies, optionally steered by a hint you type | Chat screen → ✨ button |
| **Chat summarizer**: summary, customer intent, sentiment, key details, to-dos | Chat screen → summary icon |
| **AI agent when no moderator is around**: replies on your behalf, hands off to a human when needed | App → *Settings → AI agent* |

## Why there's a server

Meta only delivers Page and Instagram messages to a **public HTTPS webhook**. A phone can't receive those directly, and automating the Facebook or Instagram apps on the phone (screen-reading or accessibility bots) breaks Meta's terms and can get the Page restricted. So the work is split:

```
Customer ──DM──▶ Meta ──webhook──▶ ChatPilot server ──▶ rules / Claude AI ──▶ Meta Send API ──▶ Customer
                                         ▲
                     REST (Bearer token) │  inbox, replies, suggestions, summaries, rules, settings
                                         ▼
                                 ChatPilot Android app (moderator)
```

```
meta-chat-bot/
├── server/    Node.js + TypeScript: webhook, rules engine, AI agent (Claude), REST API, SQLite
└── android/   Kotlin + Jetpack Compose app for moderators
```

## How a message is handled

1. A customer message arrives through the webhook. The signature is checked and duplicates are dropped.
2. **Rules first.** If an enabled auto-reply rule matches, it's sent right away.
3. **AI agent next**, depending on *Settings → AI agent*:
   - **Off**: never replies.
   - **When I'm away** (default): replies only if no moderator is available and no person has answered that chat in the last 15 minutes.
   - **Always**: replies to everything the rules don't cover.
4. The agent waits 20 seconds by default before answering. That gives a moderator time to jump in, and a burst of messages ("hi" / "question" / "do you deliver?") gets a single reply.
5. If the AI can't answer from your business info, or the customer is upset, asks for a person, or needs a refund or order change, the agent sends a hand-off message. It then pauses itself in that chat and flags it **Needs you**.

**"Available"** means one of these:
- your status is **Online**; or
- your status is **Auto**, the app has been open in the last 10 minutes, and it's within business hours (if you turned business hours on).

You can switch status from the Inbox header. Replies sent from Meta Business Suite or the Instagram app are detected too, so the bot stays quiet in chats a person is handling.

## Setup

### 1. Run the server

Requires Node.js 22.13 or newer.

```bash
cd server
cp .env.example .env      # then fill it in (see below)
npm install
npm run dev               # or: npm run build && npm start
```

| Variable | Value |
|---|---|
| `APP_API_TOKEN` | A long random string. You'll enter the same value in the app. |
| `META_APP_ID`, `META_APP_SECRET` | From your Meta app (App settings → Basic) |
| `META_VERIFY_TOKEN` | Any string. Enter the same value in Meta's webhook settings. |
| `ANTHROPIC_API_KEY` | From console.anthropic.com. Used for suggestions, summaries and the agent. |

Meta needs a public **HTTPS** URL.
- **Testing:** run `ngrok http 3000` or `cloudflared tunnel --url http://localhost:3000`.
- **Production:** deploy the included `server/Dockerfile` to any host (Railway, Render, Fly.io, a VPS) and mount a persistent volume at `/data`.

### 2. Create the Meta app

1. Go to [developers.facebook.com](https://developers.facebook.com), create an app of type **Business**, and add the **Messenger** product. Add **Instagram** too if you need it.
2. **Webhooks:**
   - Callback URL: `https://YOUR-SERVER/webhook`
   - Verify token: your `META_VERIFY_TOKEN`
   - Subscribe to `messages` and `message_echoes` for Pages, and to `messages` for Instagram.
3. Connect your Facebook Page and **subscribe the Page to the app** (Messenger → Settings → Webhooks → Add subscriptions).
4. Generate a **Page access token**. For production, use a non-expiring token from a Business Manager *System User*; normal user tokens expire.
5. **Instagram:**
   - The account must be a Professional account linked to the Page.
   - In the Instagram app, turn on *Settings → Messages → Connected tools → Allow access to messages*.
6. **Permissions:** `pages_messaging`, `pages_manage_metadata`, `pages_show_list`, plus `instagram_basic` and `instagram_manage_messages` for Instagram.
   - In Development mode, only people with a role on the app (admins, developers, testers) can message the bot.
   - To serve real customers you need **App Review** and **Business Verification**.
   - Request the **Human Agent** feature if moderators need to reply 1–7 days after a customer's last message.

### 3. Build the Android app

1. Open the `android/` folder in **Android Studio** (Ladybug or newer), let Gradle sync, and press Run. You can also build from the command line with `./gradlew assembleDebug`.
2. In the app, go to **Settings → Server**, enter your server URL and `APP_API_TOKEN`, then tap **Save & connect**.
3. Go to **Settings → Connected Pages & Instagram accounts** and add your Page (Page ID + Page access token).
   - For Instagram, add the Instagram account ID with the **linked Page's** access token.
4. Fill in **What the AI knows**: products, prices, hours, delivery, payment methods and policies. The agent answers only from this information and hands off when something isn't covered.

> Debug builds allow plain `http://` so you can test against `http://<your-PC-LAN-IP>:3000`. Release builds require HTTPS.

## Meta policy notes (built in)

- **24-hour window:** automated replies only go out in response to a customer message. Moderator replies sent 24 hours to 7 days later use the `HUMAN_AGENT` tag. Anything older is blocked until the customer writes again.
- **AI disclosure:** the first AI-written message in each chat begins with your disclosure text (Settings). Meta and several jurisdictions expect customers to know when they're talking to a bot.
- **Human hand-off:** the agent escalates instead of guessing on refunds, complaints, account issues or sensitive topics.

## REST API (used by the app)

All endpoints are under `/api` and require `Authorization: Bearer <APP_API_TOKEN>`.

| Method & path | Purpose |
|---|---|
| `GET /conversations`, `GET /conversations/:id`, `GET /conversations/:id/messages` | Inbox and history |
| `POST /conversations/:id/send` `{text}` | Moderator reply |
| `POST /conversations/:id/suggest` `{hint?}` | 3 AI reply suggestions |
| `POST /conversations/:id/summarize` | AI summary |
| `POST /conversations/:id/bot` `{paused}` | Take over / hand back to bot |
| `POST /conversations/:id/read` | Mark read |
| `GET/POST /rules`, `PUT/DELETE /rules/:id` | Auto-reply rules |
| `GET/PUT /settings` | Bot settings |
| `GET /presence`, `PUT /presence` `{status}`, `POST /presence/heartbeat` | Moderator availability |
| `GET/POST /pages`, `DELETE /pages/:id` | Connected accounts |

## Current limitations and next steps

- **Notifications:** while the app is open it refreshes every few seconds. When it's closed, Android's background limits allow a check only every 15 minutes. For instant alerts, add Firebase Cloud Messaging (FCM) push from the server.
- **One shared login:** every moderator uses the same API token. Add per-user accounts if you need an audit trail of who replied.
- **Single server instance:** data is stored in SQLite, and pending agent timers live in memory, so a restart drops replies that were waiting. Use Postgres and a job queue if you scale to several instances.
- **Text only:** customer photos and stickers show as `[sent image]`. The AI doesn't see their contents.
- **AI model:** the AI features use Claude (`claude-opus-5-5` by default; set `CLAUDE_MODEL` to change it). Each suggestion, summary or agent reply is one API call, billed to your Anthropic account.
