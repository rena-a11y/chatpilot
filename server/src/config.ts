import "dotenv/config";

function required(name: string): string {
  const value = process.env[name];
  if (!value) throw new Error(`Missing required environment variable ${name} (see .env.example)`);
  return value;
}

export const config = {
  port: Number(process.env.PORT ?? 3000),
  dbPath: process.env.DB_PATH ?? "./data/chatpilot.db",
  appApiToken: required("APP_API_TOKEN"),
  metaAppId: process.env.META_APP_ID ?? "",
  metaAppSecret: required("META_APP_SECRET"),
  metaVerifyToken: required("META_VERIFY_TOKEN"),
  graphVersion: process.env.GRAPH_API_VERSION ?? "v24.0",
  claudeModel: process.env.CLAUDE_MODEL ?? "claude-opus-5-5",
};
