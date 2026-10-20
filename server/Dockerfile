FROM node:24-slim
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY tsconfig.json ./
COPY src ./src
RUN npm run build && npm prune --omit=dev
ENV NODE_ENV=production DB_PATH=/data/chatpilot.db PORT=3000
VOLUME /data
EXPOSE 3000
CMD ["node", "dist/index.js"]
